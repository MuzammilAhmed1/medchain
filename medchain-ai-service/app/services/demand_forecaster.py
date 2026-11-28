import pandas as pd
import numpy as np
from app.schemas.demand_schemas import (
    DemandPredictRequest,
    DemandPredictResponse,
    ForecastSeriesPoint,
    InventoryRecommendation,
)


def forecast_demand(req: DemandPredictRequest) -> DemandPredictResponse:
    sample_count = len(req.history)
    org_context = f" for {req.organization_name}" if req.organization_name else ""

    if sample_count < 3:
        recs = []
        if req.expiring_soon_units > 0:
            recs.append(InventoryRecommendation(
                actionType="PRIORITIZE_EXPIRING",
                priority="HIGH",
                title=f"Prioritize {req.expiring_soon_units:,} expiring unit(s)",
                rationale="Batches are approaching expiry; dispatch via FEFO before issuing newer stock.",
                suggestedUnits=req.expiring_soon_units,
            ))
        if req.current_stock == 0:
            recs.append(InventoryRecommendation(
                actionType="REORDER_MEDICINE",
                priority="HIGH",
                title="Replenish depleted stock",
                rationale="Current inventory is 0 units and historical consumption data is limited.",
                suggestedUnits=100,
            ))
        elif sample_count == 0:
            recs.append(InventoryRecommendation(
                actionType="INVESTIGATE_DEMAND",
                priority="LOW",
                title="Log transfers to unlock regression forecasting",
                rationale="Historical dispensing/transfer points are unavailable; minimum 3 records required.",
                suggestedUnits=0,
            ))

        return DemandPredictResponse(
            medicineName=req.medicine_name,
            currentStock=req.current_stock,
            predictedDemand7d=0,
            predictedDemand30d=0,
            predictedDemand90d=0,
            recommendedStock=req.current_stock,
            shortageRisk=False,
            overstockRisk=False,
            confidence=0.0,
            modelType="linear-trend-v1.0",
            sampleCount=sample_count,
            hasSufficientData=False,
            explanation=(
                f"Insufficient historical data for demand forecasting{org_context}. Received {sample_count} historical "
                f"data point(s); a minimum of 3 observations is required to establish demand velocity."
            ),
            trendDirection="INSUFFICIENT_DATA",
            daysOfSupply=None,
            reorderQuantity=0,
            surplusQuantity=0,
            dataUsedSummary=(
                f"Observed {sample_count} supply-chain batch/transfer records{org_context}; "
                f"point-of-sale dispensing logs unavailable (estimation deferred until >=3 samples)."
            ),
            isEstimated=True,
            recommendations=recs,
            series=[],
        )

    df = pd.DataFrame([
        {"timestamp": p.timestamp, "quantity": p.quantity}
        for p in req.history
    ])
    df["timestamp"] = pd.to_datetime(df["timestamp"])
    df = df.sort_values("timestamp")

    total_qty = float(df["quantity"].sum())
    time_span = (df["timestamp"].iloc[-1] - df["timestamp"].iloc[0]).total_seconds() / 86400.0
    days_span = max(1.0, time_span)
    daily_rate = total_qty / days_span

    slope = 0.0
    if sample_count >= 5:
        df["day_index"] = (df["timestamp"] - df["timestamp"].iloc[0]).dt.total_seconds() / 86400.0
        if df["day_index"].nunique() > 1:
            poly = np.polyfit(df["day_index"], df["quantity"], deg=1)
            slope = float(poly[0])
        adjusted_daily_rate = max(0.1, daily_rate + slope * 0.5)
        model_type = "linear-trend-regression-v1.0"
        confidence = min(0.90, 0.55 + (sample_count * 0.03))
    else:
        adjusted_daily_rate = max(0.1, daily_rate)
        model_type = "rolling-average-velocity-v1.0"
        confidence = min(0.75, 0.40 + (sample_count * 0.05))

    if slope > daily_rate * 0.05:
        trend_direction = "RISING"
    elif slope < -daily_rate * 0.05:
        trend_direction = "DECLINING"
    else:
        trend_direction = "STABLE"

    p7 = int(round(adjusted_daily_rate * 7))
    p30 = int(round(adjusted_daily_rate * 30))
    p90 = int(round(adjusted_daily_rate * 90))
    recommended_stock = int(round(p30 * 1.20))

    shortage_risk = req.current_stock < p30
    overstock_risk = req.current_stock > max(100, int(p90 * 2.0))
    days_of_supply = round(req.current_stock / adjusted_daily_rate, 1) if adjusted_daily_rate > 0 else None
    reorder_quantity = max(0, recommended_stock - req.current_stock)
    surplus_quantity = max(0, req.current_stock - max(p90, recommended_stock))

    recommendations = []
    if shortage_risk:
        recommendations.append(InventoryRecommendation(
            actionType="REORDER_MEDICINE",
            priority="CRITICAL" if (days_of_supply is not None and days_of_supply < 7) else "HIGH",
            title=f"Reorder {reorder_quantity:,} unit(s) of {req.medicine_name}",
            rationale=(
                f"Current stock ({req.current_stock:,}) covers ~{days_of_supply} days at {adjusted_daily_rate:.1f} units/day, "
                f"below the 30-day safety target ({recommended_stock:,})."
            ),
            suggestedUnits=reorder_quantity,
        ))
        recommendations.append(InventoryRecommendation(
            actionType="INVESTIGATE_SHORTAGE",
            priority="MEDIUM",
            title="Expedite in-transit replenishment",
            rationale="Review pending transfers or upstream manufacturer capacity to avoid stockout.",
            suggestedUnits=max(0, p30 - req.current_stock),
        ))
    if overstock_risk:
        recommendations.append(InventoryRecommendation(
            actionType="TRANSFER_SURPLUS",
            priority="MEDIUM",
            title=f"Transfer {surplus_quantity:,} surplus unit(s)",
            rationale=(
                f"Inventory ({req.current_stock:,}) exceeds 90-day projected demand ({p90:,}). "
                f"Reallocate stock to facilities facing higher demand."
            ),
            suggestedUnits=surplus_quantity,
        ))
        recommendations.append(InventoryRecommendation(
            actionType="REDUCE_OVERSTOCK",
            priority="LOW",
            title="Pause scheduled procurement",
            rationale=f"Current cover (~{days_of_supply} days) avoids excess holding and obsolescence cost.",
            suggestedUnits=surplus_quantity,
        ))
    if req.expiring_soon_units > 0:
        recommendations.append(InventoryRecommendation(
            actionType="PRIORITIZE_EXPIRING",
            priority="HIGH",
            title=f"Prioritize {req.expiring_soon_units:,} unit(s) nearing expiry",
            rationale="Follow FEFO dispatch rules immediately to minimize expiry write-offs.",
            suggestedUnits=req.expiring_soon_units,
        ))
    if trend_direction == "RISING" and not shortage_risk:
        recommendations.append(InventoryRecommendation(
            actionType="INVESTIGATE_DEMAND",
            priority="LOW",
            title="Monitor upward demand velocity",
            rationale=f"Transfer velocity shows a rising trend (+{slope:.1f} units/day slope). Prepare buffer stock.",
            suggestedUnits=max(0, p7),
        ))

    # Build Actual vs Predicted series for visualization
    series = []
    recent_points = df.tail(4).reset_index(drop=True)
    for idx, row in recent_points.iterrows():
        est_point = int(round(max(1.0, (daily_rate + slope * (idx * 7)) * 7)))
        series.append(ForecastSeriesPoint(
            label=f"Obs #{idx + 1}",
            actualDemand=int(row["quantity"]),
            predictedDemand=est_point,
        ))

    horizon_steps = [
        ("+7d", p7),
        ("+14d", int(round(adjusted_daily_rate * 14))),
        ("+30d", p30),
    ]
    if req.forecast_days >= 60:
        horizon_steps.append(("+60d", int(round(adjusted_daily_rate * 60))))
    if req.forecast_days >= 90:
        horizon_steps.append(("+90d", p90))
    for lbl, val in horizon_steps:
        series.append(ForecastSeriesPoint(label=lbl, actualDemand=None, predictedDemand=val))

    data_summary = (
        f"Computed from {sample_count} supply-chain batch & transfer movements over {days_span:.1f} days{org_context} "
        f"(proxy for dispensing demand when hospital/POS logs are absent)."
    )
    explanation = (
        f"Based on {sample_count} historical movements over {days_span:.1f} days, "
        f"average daily consumption is {adjusted_daily_rate:.1f} units ({trend_direction} trend). "
        f"Projected 30-day requirement: {p30} units. Current inventory: {req.current_stock} units."
    )

    return DemandPredictResponse(
        medicineName=req.medicine_name,
        currentStock=req.current_stock,
        predictedDemand7d=p7,
        predictedDemand30d=p30,
        predictedDemand90d=p90,
        recommendedStock=recommended_stock,
        shortageRisk=shortage_risk,
        overstockRisk=overstock_risk,
        confidence=round(confidence, 2),
        modelType=model_type,
        sampleCount=sample_count,
        hasSufficientData=True,
        explanation=explanation,
        trendDirection=trend_direction,
        daysOfSupply=days_of_supply,
        reorderQuantity=reorder_quantity,
        surplusQuantity=surplus_quantity,
        dataUsedSummary=data_summary,
        isEstimated=True,
        recommendations=recommendations,
        series=series,
    )
