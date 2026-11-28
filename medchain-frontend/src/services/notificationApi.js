import { api } from "./apiClient";

export const notificationApi = {
  getNotifications: (page = 0, size = 50, filters = {}) => {
    const params = new URLSearchParams({ page: String(page), size: String(size) });
    if (filters.category && filters.category !== "ALL") params.set("category", filters.category);
    if (filters.severity && filters.severity !== "ALL") params.set("severity", filters.severity);
    if (filters.status && filters.status !== "ALL") params.set("status", filters.status);
    if (filters.unreadOnly) params.set("unreadOnly", "true");
    if (filters.q) params.set("q", filters.q);
    return api.get(`/v1/notifications?${params.toString()}`);
  },
  getUnreadCount: () => api.get("/v1/notifications/unread-count"),
  markAsRead: (id) => api.patch(`/v1/notifications/${id}/read`),
  acknowledge: (id) => api.patch(`/v1/notifications/${id}/acknowledge`),
  resolve: (id) => api.patch(`/v1/notifications/${id}/resolve`),
  markAllAsRead: () => api.post("/v1/notifications/read-all"),
  evaluateAlerts: () => api.post("/v1/notifications/evaluate"),
};
