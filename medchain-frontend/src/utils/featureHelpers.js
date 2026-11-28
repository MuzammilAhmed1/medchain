export const STORAGE_CATEGORY_PRESETS = {
  COLD_CHAIN_STANDARD: { label: "Standard Cold Chain (2°C – 8°C)", minTemp: 2, maxTemp: 8, minHumidity: 30, maxHumidity: 65 },
  ULTRA_COLD_VACCINE: { label: "Ultra-Cold Vaccine (-80°C – -60°C)", minTemp: -80, maxTemp: -60, minHumidity: 20, maxHumidity: 55 },
  FROZEN_BIOLOGIC: { label: "Frozen Biologic (-25°C – -15°C)", minTemp: -25, maxTemp: -15, minHumidity: 25, maxHumidity: 60 },
  AMBIENT_CONTROLLED: { label: "Controlled Ambient (15°C – 25°C)", minTemp: 15, maxTemp: 25, minHumidity: 30, maxHumidity: 60 },
};

export function classifyColdChainReading(temp, humidity, thresholds = {}) {
  const minTemp = thresholds.minTemp ?? 2.0;
  const maxTemp = thresholds.maxTemp ?? 8.0;
  const minHumidity = thresholds.minHumidity ?? 30.0;
  const maxHumidity = thresholds.maxHumidity ?? 65.0;

  const tempBreach = temp < minTemp || temp > maxTemp;
  const humBreach = humidity != null && (humidity < minHumidity || humidity > maxHumidity);
  const severe = tempBreach && (temp >= maxTemp + 5.0 || temp <= minTemp - 3.0);

  if (severe) return "CRITICAL";
  if (tempBreach || humBreach) return "WARNING";
  return "SAFE";
}

export function validateBatchDates(manufacturingDate, expiryDate) {
  if (!manufacturingDate || !expiryDate) return false;
  return expiryDate > manufacturingDate;
}

export function computeRecallCompletionPct(recovered = 0, disposed = 0, total = 0) {
  if (!total || total <= 0) return 0;
  return Math.min(100, Math.round(((recovered + disposed) / total) * 1000) / 10);
}
