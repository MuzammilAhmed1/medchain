import { api } from "./apiClient";

export const forecastApi = {
  getDemandPredictions: (filters = {}) => {
    const params = new URLSearchParams();
    if (filters.medicine) params.set("medicine", filters.medicine);
    if (filters.organizationId) params.set("organizationId", filters.organizationId);
    if (filters.forecastDays) params.set("forecastDays", String(filters.forecastDays));
    const qs = params.toString();
    return api.get(`/v1/predictions/demand${qs ? `?${qs}` : ""}`);
  },
  getExpiryPrediction: (batchId) => api.get(`/v1/predictions/expiry/${batchId}`),
  getHighExpiryRisk: () => api.get("/v1/predictions/expiry"),
};
