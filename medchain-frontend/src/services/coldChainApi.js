import { api } from "./apiClient";

export const coldChainApi = {
  getReadings: (batchId, hours) =>
    api.get(`/v1/cold-chain/batches/${batchId}${hours ? `?hours=${hours}` : ""}`),
  getSummary: (batchId) => api.get(`/v1/cold-chain/batches/${batchId}/summary`),
  updateThresholds: (batchId, data) => api.put(`/v1/cold-chain/batches/${batchId}/thresholds`, data),
  getAlerts: (batchId) => api.get(`/v1/cold-chain/batches/${batchId}/alerts`),
  getActiveAlerts: () => api.get("/v1/cold-chain/alerts/active"),
  updateAlertStatus: (alertId, status) => api.patch(`/v1/cold-chain/alerts/${alertId}/status`, { status }),
  recordReading: (data) => api.post("/v1/cold-chain/readings", data),
  listSimulations: () => api.get("/v1/cold-chain/simulations"),
  getSimulation: (batchId) => api.get(`/v1/cold-chain/simulations/${batchId}`),
  startSimulation: (batchId, data = {}) => api.post(`/v1/cold-chain/simulations/${batchId}/start`, data),
  pauseSimulation: (batchId) => api.post(`/v1/cold-chain/simulations/${batchId}/pause`),
  resumeSimulation: (batchId) => api.post(`/v1/cold-chain/simulations/${batchId}/resume`),
  stopSimulation: (batchId) => api.post(`/v1/cold-chain/simulations/${batchId}/stop`),
  setSimulationMode: (batchId, conditionMode) =>
    api.post(`/v1/cold-chain/simulations/${batchId}/mode`, { conditionMode }),
  resetSimulation: (batchId) => api.post(`/v1/cold-chain/simulations/${batchId}/reset`),
};
