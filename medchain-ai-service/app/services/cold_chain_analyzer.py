import numpy as np
from app.schemas.cold_chain_schemas import ColdChainAnalyzeRequest, ColdChainAnalyzeResponse


def analyze_cold_chain(req: ColdChainAnalyzeRequest) -> ColdChainAnalyzeResponse:
    if not req.readings:
        return ColdChainAnalyzeResponse(
            batchId=req.batch_id,
            excursionDetected=False,
            durationMinutes=0,
            maxTemperature=0.0,
            minTemperature=0.0,
            fluctuationRate=0.0,
            degreeMinutesExcursion=0.0,
            spoilageRisk="LOW",
            reason="No sensor readings submitted for cold-chain excursion evaluation.",
        )

    temps = [r.temperature for r in req.readings]
    hums = [r.humidity for r in req.readings if r.humidity is not None]
    max_t = float(max(temps))
    min_t = float(min(temps))
    max_h = round(float(max(hums)), 2) if hums else None
    min_h = round(float(min(hums)), 2) if hums else None
    fluctuation = float(np.std(temps)) if len(temps) > 1 else 0.0

    # Sort by timestamp
    sorted_readings = sorted(req.readings, key=lambda x: x.timestamp)

    total_excursion_seconds = 0.0
    degree_minutes = 0.0
    temp_excursion_points = []
    hum_excursion_points = []

    for i in range(len(sorted_readings)):
        r = sorted_readings[i]
        t = r.temperature
        h = r.humidity
        is_temp_excursion = (t < req.min_permitted) or (t > req.max_permitted)
        is_hum_excursion = h is not None and ((h < req.min_humidity) or (h > req.max_humidity))

        if i + 1 < len(sorted_readings):
            delta_sec = (sorted_readings[i+1].timestamp - r.timestamp).total_seconds()
            interval_sec = max(10.0, min(1800.0, delta_sec))
        else:
            interval_sec = 60.0 if len(sorted_readings) > 1 else 300.0

        if is_temp_excursion:
            temp_excursion_points.append(t)
            total_excursion_seconds += interval_sec
            excess = (t - req.max_permitted) if t > req.max_permitted else (req.min_permitted - t)
            degree_minutes += excess * (interval_sec / 60.0)
        elif is_hum_excursion:
            total_excursion_seconds += interval_sec

        if is_hum_excursion:
            hum_excursion_points.append(h)

    duration_minutes = int(round(total_excursion_seconds / 60.0))
    temp_excursion_detected = len(temp_excursion_points) > 0
    hum_excursion_detected = len(hum_excursion_points) > 0
    excursion_detected = temp_excursion_detected or hum_excursion_detected

    if not excursion_detected:
        spoilage_risk = "LOW"
        reason = (
            f"All {len(req.readings)} telemetry readings remained within safe range "
            f"({req.min_permitted}°C – {req.max_permitted}°C"
            + (f", humidity {req.min_humidity:.0f}% – {req.max_humidity:.0f}%" if hums else "")
            + f"). Peak: {max_t:.1f}°C, Low: {min_t:.1f}°C."
        )
    else:
        severe_temp_margin = (max_t - req.max_permitted >= 6.0) or (req.min_permitted - min_t >= 4.0)
        high_temp_margin = (max_t - req.max_permitted >= 2.0) or (req.min_permitted - min_t >= 1.5)
        repeated_count = len(temp_excursion_points) + len(hum_excursion_points)

        if degree_minutes >= 120.0 or duration_minutes >= 60 or severe_temp_margin or (len(temp_excursion_points) >= 5 and high_temp_margin):
            spoilage_risk = "CRITICAL"
            reason = (
                f"Critical cold-chain breach: temperature reached {max_t:.1f}°C / {min_t:.1f}°C "
                f"(safe {req.min_permitted}°C – {req.max_permitted}°C) across {duration_minutes} min "
                f"({degree_minutes:.1f} degree-minutes, {repeated_count} anomalous readings). High spoilage risk."
            )
        elif degree_minutes >= 30.0 or duration_minutes >= 20 or high_temp_margin or len(temp_excursion_points) >= 3 or len(hum_excursion_points) >= 4:
            spoilage_risk = "HIGH"
            if hum_excursion_detected and not temp_excursion_detected:
                reason = (
                    f"Prolonged humidity breach: recorded humidity {min_h:.1f}%–{max_h:.1f}% exceeded safe "
                    f"range ({req.min_humidity:.0f}% – {req.max_humidity:.0f}%) across {len(hum_excursion_points)} readings."
                )
            else:
                reason = (
                    f"Significant cold-chain excursion: peak {max_t:.1f}°C outside ({req.min_permitted}°C – {req.max_permitted}°C) "
                    f"for {duration_minutes} min ({degree_minutes:.1f} degree-minutes)."
                )
        else:
            spoilage_risk = "MEDIUM"
            if hum_excursion_detected and not temp_excursion_detected:
                reason = (
                    f"Minor humidity excursion ({min_h:.1f}%–{max_h:.1f}% outside {req.min_humidity:.0f}%–{req.max_humidity:.0f}%). "
                    f"Monitoring recommended."
                )
            else:
                reason = (
                    f"Minor temperature excursion outside ({req.min_permitted}°C – {req.max_permitted}°C) for {duration_minutes} min "
                    f"({degree_minutes:.1f} degree-minutes). Monitoring recommended."
                )

    return ColdChainAnalyzeResponse(
        batchId=req.batch_id,
        excursionDetected=excursion_detected,
        humidityExcursionDetected=hum_excursion_detected,
        durationMinutes=duration_minutes,
        maxTemperature=round(max_t, 2),
        minTemperature=round(min_t, 2),
        maxHumidity=max_h,
        minHumidity=min_h,
        fluctuationRate=round(fluctuation, 2),
        degreeMinutesExcursion=round(degree_minutes, 2),
        spoilageRisk=spoilage_risk,
        reason=reason,
    )
