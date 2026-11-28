import { useCallback, useEffect, useState } from "react";
import { useNavigate } from "react-router-dom";
import {
  Bell,
  Search,
  Check,
  CheckCheck,
  AlertTriangle,
  ShieldAlert,
  Thermometer,
  ArrowRightLeft,
  Package,
  AlertOctagon,
  RefreshCw,
  ScanSearch,
  ExternalLink,
} from "lucide-react";
import { PageHeader, Card, CardBody, Button } from "../../components/ui";
import { notificationApi } from "../../services/notificationApi";
import { useEventSource } from "../../hooks/useEventSource";

const CATEGORIES = ["ALL", "EXPIRY", "COLD_CHAIN", "SUPPLY_CHAIN", "AI_RISK", "RECALL"];
const SEVERITIES = ["ALL", "CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO"];
const STATUSES = ["ALL", "ACTIVE", "ACKNOWLEDGED", "RESOLVED"];

export default function NotificationCenter() {
  const navigate = useNavigate();
  const [notifications, setNotifications] = useState([]);
  const [loading, setLoading] = useState(false);
  const [evaluating, setEvaluating] = useState(false);
  const [banner, setBanner] = useState("");
  const [category, setCategory] = useState("ALL");
  const [severity, setSeverity] = useState("ALL");
  const [status, setStatus] = useState("ALL");
  const [unreadOnly, setUnreadOnly] = useState(false);
  const [search, setSearch] = useState("");

  const loadNotifications = useCallback(async () => {
    setLoading(true);
    try {
      const res = await notificationApi.getNotifications(0, 100, {
        category,
        severity,
        status,
        unreadOnly,
        q: search.trim(),
      });
      setNotifications(res.content || []);
    } catch (err) {
      setBanner(err.message || "Failed to load alerts.");
    } finally {
      setLoading(false);
    }
  }, [category, severity, status, unreadOnly, search]);

  useEffect(() => {
    loadNotifications();
  }, [loadNotifications]);

  useEventSource({
    NOTIFICATION: () => loadNotifications(),
    NOTIFICATION_UPDATED: () => loadNotifications(),
  });

  const handleEvaluateSweep = async () => {
    setEvaluating(true);
    setBanner("");
    try {
      const res = await notificationApi.evaluateAlerts();
      setBanner(`Intelligent alert scan completed (${res.evaluated ?? 0} condition(s) checked with deduplication).`);
      await loadNotifications();
    } catch (err) {
      setBanner(err.message || "Failed to run alert sweep.");
    } finally {
      setEvaluating(false);
    }
  };

  const handleAcknowledge = async (id) => {
    try {
      const updated = await notificationApi.acknowledge(id);
      setNotifications((prev) => prev.map((n) => (n.id === id ? updated : n)));
    } catch (err) {
      setBanner(err.message || "Could not acknowledge alert.");
    }
  };

  const handleResolve = async (id) => {
    try {
      const updated = await notificationApi.resolve(id);
      setNotifications((prev) => prev.map((n) => (n.id === id ? updated : n)));
    } catch (err) {
      setBanner(err.message || "Could not resolve alert.");
    }
  };

  const handleMarkRead = async (id) => {
    try {
      await notificationApi.markAsRead(id);
      setNotifications((prev) => prev.map((n) => (n.id === id ? { ...n, isRead: true } : n)));
    } catch (err) {
      setBanner(err.message || "Could not mark alert as read.");
    }
  };

  const handleMarkAllRead = async () => {
    try {
      await notificationApi.markAllAsRead();
      setNotifications((prev) => prev.map((n) => ({ ...n, isRead: true })));
    } catch (err) {
      setBanner(err.message || "Could not mark all alerts as read.");
    }
  };

  const handleOpenTarget = async (n) => {
    if (!n.isRead) {
      await handleMarkRead(n.id);
    }
    if (n.actionUrl) {
      navigate(n.actionUrl);
    } else if (n.referenceType === "BATCH" && n.referenceId) {
      navigate(`/app/batches/${n.referenceId}`);
    } else if (n.referenceType === "SHIPMENT" && n.referenceId) {
      navigate(`/app/transfers/${n.referenceId}`);
    } else if (n.referenceType === "RECALL") {
      navigate("/app/recalls");
    }
  };

  const getSeverityBadge = (sev) => {
    switch (sev) {
      case "CRITICAL":
        return "bg-danger text-white";
      case "HIGH":
        return "bg-red-100 text-red-800 border border-red-200";
      case "MEDIUM":
        return "bg-amber-100 text-amber-800 border border-amber-200";
      case "LOW":
        return "bg-sky-50 text-sky-700 border border-sky-200";
      default:
        return "bg-canvas text-ink-muted border border-border";
    }
  };

  const getStatusBadge = (st) => {
    switch (st) {
      case "RESOLVED":
        return "bg-emerald-50 text-emerald-700 border border-emerald-200";
      case "ACKNOWLEDGED":
        return "bg-blue-50 text-blue-700 border border-blue-200";
      default:
        return "bg-amber-50 text-amber-800 border border-amber-200";
    }
  };

  const getIcon = (cat) => {
    switch (cat) {
      case "COLD_CHAIN":
        return <Thermometer size={18} className="text-danger" />;
      case "EXPIRY":
        return <AlertTriangle size={18} className="text-amber-600" />;
      case "RECALL":
        return <AlertOctagon size={18} className="text-danger" />;
      case "AI_RISK":
        return <ShieldAlert size={18} className="text-danger" />;
      case "SUPPLY_CHAIN":
        return <ArrowRightLeft size={18} className="text-primary" />;
      default:
        return <Package size={18} className="text-ink-muted" />;
    }
  };

  const activeCount = notifications.filter((n) => n.status === "ACTIVE").length;
  const criticalCount = notifications.filter((n) => n.severity === "CRITICAL" && n.status !== "RESOLVED").length;
  const unreadCount = notifications.filter((n) => !n.isRead).length;

  return (
    <div className="space-y-6">
      <PageHeader
        title="Intelligent Alert & Notification Center"
        description="Role-aware, deduplicated alerts across medicine expiry, simulated cold-chain telemetry, delayed shipments, AI risk, and recalls."
        action={
          <div className="flex flex-wrap items-center gap-2">
            <Button variant="secondary" size="sm" onClick={handleEvaluateSweep} disabled={evaluating}>
              <ScanSearch size={14} className={evaluating ? "animate-spin mr-1.5" : "mr-1.5"} />
              {evaluating ? "Scanning…" : "Run Alert Scan"}
            </Button>
            {unreadCount > 0 && (
              <Button variant="secondary" size="sm" onClick={handleMarkAllRead}>
                <CheckCheck size={14} className="mr-1.5" /> Mark All Read
              </Button>
            )}
            <Button variant="ghost" size="sm" onClick={loadNotifications} disabled={loading}>
              <RefreshCw size={14} className={loading ? "animate-spin" : ""} />
            </Button>
          </div>
        }
      />

      {/* Summary KPIs */}
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Total Alerts</span>
          <span className="text-h2 font-bold text-ink">{notifications.length}</span>
        </Card>
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Active Alerts</span>
          <span className="text-h2 font-bold text-amber-700">{activeCount}</span>
        </Card>
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Critical Unresolved</span>
          <span className="text-h2 font-bold text-danger">{criticalCount}</span>
        </Card>
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Unread</span>
          <span className="text-h2 font-bold text-primary">{unreadCount}</span>
        </Card>
      </div>

      {banner && (
        <div className="p-3 bg-primary-tint/40 border border-primary/20 rounded-xs text-small text-ink flex items-center justify-between">
          <span>{banner}</span>
          <button onClick={() => setBanner("")} className="text-xs text-primary font-medium hover:underline">
            Dismiss
          </button>
        </div>
      )}

      {/* Filter Bar */}
      <Card>
        <CardBody className="space-y-4">
          <div className="grid sm:grid-cols-2 lg:grid-cols-5 gap-3 items-center">
            <div className="relative lg:col-span-2">
              <Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-ink-muted" />
              <input
                type="text"
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                placeholder="Search alerts, batch IDs, or shipments…"
                className="w-full pl-9 pr-3 py-2 bg-canvas border border-border rounded-xs text-small text-ink focus:outline-hidden focus:border-primary"
              />
            </div>

            <select
              value={category}
              onChange={(e) => setCategory(e.target.value)}
              className="px-3 py-2 bg-canvas border border-border rounded-xs text-small text-ink"
            >
              {CATEGORIES.map((c) => (
                <option key={c} value={c}>
                  Category: {c.replace("_", " ")}
                </option>
              ))}
            </select>

            <select
              value={severity}
              onChange={(e) => setSeverity(e.target.value)}
              className="px-3 py-2 bg-canvas border border-border rounded-xs text-small text-ink"
            >
              {SEVERITIES.map((s) => (
                <option key={s} value={s}>
                  Severity: {s}
                </option>
              ))}
            </select>

            <select
              value={status}
              onChange={(e) => setStatus(e.target.value)}
              className="px-3 py-2 bg-canvas border border-border rounded-xs text-small text-ink"
            >
              {STATUSES.map((st) => (
                <option key={st} value={st}>
                  Status: {st}
                </option>
              ))}
            </select>
          </div>

          <label className="inline-flex items-center gap-2 text-small text-ink cursor-pointer">
            <input
              type="checkbox"
              checked={unreadOnly}
              onChange={(e) => setUnreadOnly(e.target.checked)}
              className="rounded-xs border-border"
            />
            Show unread alerts only
          </label>
        </CardBody>
      </Card>

      {/* Alert List */}
      <Card>
        {loading && notifications.length === 0 ? (
          <div className="p-12 text-center text-ink-muted">Loading alerts…</div>
        ) : notifications.length === 0 ? (
          <div className="p-12 text-center text-ink-muted">
            <Bell size={36} className="mx-auto mb-2 opacity-30" />
            <p className="font-medium text-ink">No matching alerts</p>
            <p className="text-small mt-1">Adjust filters or click &ldquo;Run Alert Scan&rdquo; to evaluate current supply-chain state.</p>
          </div>
        ) : (
          <div className="divide-y divide-border">
            {notifications.map((n) => (
              <div
                key={n.id}
                className={`p-4 sm:p-5 transition-colors ${!n.isRead ? "bg-primary-tint/20" : "bg-surface"}`}
              >
                <div className="flex flex-col md:flex-row md:items-start justify-between gap-4">
                  <div className="flex items-start gap-3 flex-1 min-w-0">
                    <div className="p-2 rounded-xs bg-canvas border border-border shrink-0 mt-0.5">
                      {getIcon(n.category)}
                    </div>
                    <div className="space-y-1.5 min-w-0 flex-1">
                      <div className="flex flex-wrap items-center gap-2">
                        {!n.isRead && <span className="w-2 h-2 rounded-full bg-primary" title="Unread" />}
                        <h3 className="text-body font-semibold text-ink">{n.title}</h3>
                        <span className={`px-2 py-0.5 rounded-full text-[11px] font-bold uppercase ${getSeverityBadge(n.severity)}`}>
                          {n.severity}
                        </span>
                        <span className={`px-2 py-0.5 rounded-full text-[11px] font-medium uppercase ${getStatusBadge(n.status)}`}>
                          {n.status}
                        </span>
                        <span className="px-2 py-0.5 rounded-xs text-[11px] font-medium bg-canvas border border-border text-ink-muted">
                          {n.category}
                        </span>
                        {n.occurrenceCount > 1 && (
                          <span className="px-2 py-0.5 rounded-full text-[11px] font-mono bg-canvas border border-border text-ink">
                            ×{n.occurrenceCount} deduplicated
                          </span>
                        )}
                      </div>

                      <p className="text-small text-ink-muted leading-relaxed">{n.message}</p>

                      <div className="flex flex-wrap items-center gap-3 text-xs text-ink-muted pt-1">
                        <span>First: {new Date(n.createdAt).toLocaleString()}</span>
                        {n.lastOccurredAt && n.lastOccurredAt !== n.createdAt && (
                          <span>Latest: {new Date(n.lastOccurredAt).toLocaleString()}</span>
                        )}
                        {n.referenceId && (
                          <span className="font-mono bg-canvas px-1.5 py-0.5 rounded-xs border border-border text-ink">
                            {n.referenceType}: {n.referenceId}
                          </span>
                        )}
                      </div>
                    </div>
                  </div>

                  <div className="flex flex-wrap items-center gap-2 shrink-0">
                    {(n.actionUrl || n.referenceId) && (
                      <Button variant="secondary" size="sm" onClick={() => handleOpenTarget(n)}>
                        Open <ExternalLink size={12} className="ml-1" />
                      </Button>
                    )}
                    {n.status === "ACTIVE" && (
                      <Button variant="secondary" size="sm" onClick={() => handleAcknowledge(n.id)}>
                        Acknowledge
                      </Button>
                    )}
                    {n.status !== "RESOLVED" && (
                      <Button variant="ghost" size="sm" onClick={() => handleResolve(n.id)}>
                        <Check size={13} className="mr-1" /> Resolve
                      </Button>
                    )}
                  </div>
                </div>
              </div>
            ))}
          </div>
        )}
      </Card>
    </div>
  );
}
