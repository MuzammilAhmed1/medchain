from datetime import datetime
from typing import List, Optional
from pydantic import BaseModel, Field


class HistoricalDemandPoint(BaseModel):
    timestamp: datetime
    quantity: int


class InventoryRecommendation(BaseModel):
    action_type: str = Field(alias="actionType")
    priority: str
    title: str
    rationale: str
    suggested_units: int = Field(default=0, alias="suggestedUnits")

    model_config = {"populate_by_name": True}


class ForecastSeriesPoint(BaseModel):
    label: str
    actual_demand: Optional[int] = Field(default=None, alias="actualDemand")
    predicted_demand: int = Field(alias="predictedDemand")

    model_config = {"populate_by_name": True}


class DemandPredictRequest(BaseModel):
    medicine_name: str = Field(alias="medicineName")
    current_stock: int = Field(ge=0, alias="currentStock")
    forecast_days: int = Field(default=30, ge=1, le=365, alias="forecastDays")
    expiring_soon_units: int = Field(default=0, ge=0, alias="expiringSoonUnits")
    organization_name: Optional[str] = Field(default=None, alias="organizationName")
    history: List[HistoricalDemandPoint] = Field(default_factory=list)

    model_config = {"populate_by_name": True}


class DemandPredictResponse(BaseModel):
    medicine_name: str = Field(alias="medicineName")
    current_stock: int = Field(alias="currentStock")
    predicted_demand_7d: int = Field(alias="predictedDemand7d")
    predicted_demand_30d: int = Field(alias="predictedDemand30d")
    predicted_demand_90d: int = Field(alias="predictedDemand90d")
    recommended_stock: int = Field(alias="recommendedStock")
    shortage_risk: bool = Field(alias="shortageRisk")
    overstock_risk: bool = Field(alias="overstockRisk")
    confidence: float
    model_type: str = Field(alias="modelType")
    sample_count: int = Field(alias="sampleCount")
    has_sufficient_data: bool = Field(alias="hasSufficientData")
    explanation: str
    trend_direction: str = Field(default="STABLE", alias="trendDirection")
    days_of_supply: Optional[float] = Field(default=None, alias="daysOfSupply")
    reorder_quantity: int = Field(default=0, alias="reorderQuantity")
    surplus_quantity: int = Field(default=0, alias="surplusQuantity")
    data_used_summary: str = Field(default="", alias="dataUsedSummary")
    is_estimated: bool = Field(default=False, alias="isEstimated")
    recommendations: List[InventoryRecommendation] = Field(default_factory=list)
    series: List[ForecastSeriesPoint] = Field(default_factory=list)

    model_config = {"populate_by_name": True}
