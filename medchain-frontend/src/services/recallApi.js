import { api } from "./apiClient";

export const recallApi = {
  list: (filters = {}) => {
    const params = new URLSearchParams();
    if (filters.status && filters.status !== "ALL") params.set("status", filters.status);
    if (filters.severity && filters.severity !== "ALL") params.set("severity", filters.severity);
    if (filters.q) params.set("q", filters.q);
    const qs = params.toString();
    return api.get(`/v1/recalls${qs ? `?${qs}` : ""}`);
  },
  get: (recallId) => api.get(`/v1/recalls/${recallId}`),
  initiate: (data) => api.post("/v1/recalls", data),
  acknowledge: (recallId) => api.post(`/v1/recalls/${recallId}/acknowledge`),
  updateRecovery: (recallId, data) => api.put(`/v1/recalls/${recallId}/recovery`, data),
  close: (recallId) => api.post(`/v1/recalls/${recallId}/close`),
};
