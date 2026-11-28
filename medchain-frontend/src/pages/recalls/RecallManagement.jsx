import { useCallback, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import {
  AlertOctagon,
  Plus,
  Search,
  RefreshCw,
  CheckCircle2,
  ShieldAlert,
  Building2,
  Truck,
  Link2,
  X,
} from "lucide-react";
import { PageHeader, Card, CardHeader, CardBody, Button, Input, Alert } from "../../components/ui";
import { recallApi } from "../../services/recallApi";
import { batchApi } from "../../services/batchApi";
import { useAuth, ROLES } from "../../context/AuthContext";
import { useEventSource } from "../../hooks/useEventSource";

const SEVERITIES = ["ALL", "CRITICAL", "HIGH", "MEDIUM", "LOW"];
const STATUSES = ["ALL", "INITIATED", "NOTIFICATIONS_SENT", "ACKNOWLEDGED", "RECOVERY_IN_PROGRESS", "RECOVERED", "CLOSED"];

export default function RecallManagement() {
  const { user } = useAuth();
  const [recalls, setRecalls] = useState([]);
  const [batches, setBatches] = useState([]);
  const [selected, setSelected] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [success, setSuccess] = useState("");
  const [statusFilter, setStatusFilter] = useState("ALL");
  const [severityFilter, setSeverityFilter] = useState("ALL");
  const [search, setSearch] = useState("");

  // Initiate recall modal
  const [showInitiateModal, setShowInitiateModal] = useState(false);
  const [initForm, setInitForm] = useState({
    batchId: "",
    severity: "CRITICAL",
    reason: "",
    description: "",
    requiredAction: "Quarantine batch immediately, halt transfers/dispensing, and log stock recovery.",
  });
  const [submittingInit, setSubmittingInit] = useState(false);

  // Recovery reporting form
  const [recoveryForm, setRecoveryForm] = useState({
    reportedAffectedUnits: 0,
    recoveredUnits: 0,
    disposedUnits: 0,
    recoveryStatus: "RECOVERY_IN_PROGRESS",
    recoveryNotes: "",
  });
  const [submittingRecovery, setSubmittingRecovery] = useState(false);

  const loadData = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      const [recallList, batchList] = await Promise.all([
        recallApi.list({ status: statusFilter, severity: severityFilter, q: search.trim() }),
        batchApi.list().catch(() => []),
      ]);
      const items = recallList || [];
      setRecalls(items);
      setBatches(batchList || []);
      setSelected((prev) => {
        if (!items.length) return null;
        if (prev) {
          return items.find((r) => r.recallId === prev.recallId) || items[0];
        }
        return items[0];
      });
    } catch (err) {
      setError(err.message || "Failed to load recall cases.");
    } finally {
      setLoading(false);
    }
  }, [statusFilter, severityFilter, search]);

  useEffect(() => {
    loadData();
  }, [loadData]);

  useEventSource({
    RECALL_UPDATED: () => loadData(),
  });

  const canInitiate = user?.role === ROLES.MANUFACTURER || user?.role === ROLES.ADMIN;
  const eligibleBatches = batches.filter((b) => b.status !== "RECALLED");

  const handleInitiateSubmit = async (e) => {
    e.preventDefault();
    if (!initForm.batchId || !initForm.reason.trim()) {
      setError("Batch ID and Recall Reason are required.");
      return;
    }
    setSubmittingInit(true);
    setError("");
    setSuccess("");
    try {
      const created = await recallApi.initiate(initForm);
      setShowInitiateModal(false);
      setInitForm({
        batchId: "",
        severity: "CRITICAL",
        reason: "",
        description: "",
        requiredAction: "Quarantine batch immediately, halt transfers/dispensing, and log stock recovery.",
      });
      setSelected(created);
      setSuccess(`Recall ${created.recallId} initiated and affected organizations notified.`);
      await loadData();
    } catch (err) {
      setError(err.message || "Failed to initiate recall.");
    } finally {
      setSubmittingInit(false);
    }
  };

  const handleAcknowledge = async (recallId) => {
    setError("");
    try {
      const updated = await recallApi.acknowledge(recallId);
      setSelected(updated);
      setSuccess(`Recall ${recallId} acknowledged.`);
      await loadData();
    } catch (err) {
      setError(err.message || "Could not acknowledge recall.");
    }
  };

  const handleUpdateRecovery = async (e) => {
    e.preventDefault();
    if (!selected) return;
    setSubmittingRecovery(true);
    setError("");
    setSuccess("");
    try {
      const updated = await recallApi.updateRecovery(selected.recallId, {
        reportedAffectedUnits: Number(recoveryForm.reportedAffectedUnits) || 0,
        recoveredUnits: Number(recoveryForm.recoveredUnits) || 0,
        disposedUnits: Number(recoveryForm.disposedUnits) || 0,
        recoveryStatus: recoveryForm.recoveryStatus,
        recoveryNotes: recoveryForm.recoveryNotes,
      });
      setSelected(updated);
      setSuccess(`Updated recovery status for ${selected.recallId}.`);
      await loadData();
    } catch (err) {
      setError(err.message || "Failed to update recovery metrics.");
    } finally {
      setSubmittingRecovery(false);
    }
  };

  const handleCloseRecall = async (recallId) => {
    if (!window.confirm(`Close recall case ${recallId}?`)) return;
    setError("");
    try {
      const updated = await recallApi.close(recallId);
      setSelected(updated);
      setSuccess(`Recall ${recallId} closed.`);
      await loadData();
    } catch (err) {
      setError(err.message || "Could not close recall.");
    }
  };

  const activeRecalls = recalls.filter((r) => r.status !== "CLOSED").length;
  const totalDistributed = recalls.reduce((sum, r) => sum + (r.distributedQuantity || 0), 0);
  const totalRecovered = recalls.reduce((sum, r) => sum + (r.recoveredQuantity || 0) + (r.disposedQuantity || 0), 0);
  const totalPending = recalls.reduce((sum, r) => sum + (r.pendingRecoveryQuantity || 0), 0);
  const avgCompletion = recalls.length
    ? (recalls.reduce((sum, r) => sum + (r.completionPercentage || 0), 0) / recalls.length).toFixed(1)
    : "0.0";

  const myOrgAffectedEntry = selected?.affectedOrganizations?.find(
    (o) => o.organizationName === user?.organization
  );

  const severityBadge = (sev) => {
    switch (sev) {
      case "CRITICAL":
        return "bg-danger text-white";
      case "HIGH":
        return "bg-red-100 text-red-800 border border-red-200";
      case "MEDIUM":
        return "bg-amber-100 text-amber-800 border border-amber-200";
      default:
        return "bg-canvas text-ink-muted border border-border";
    }
  };

  return (
    <div className="space-y-6">
      <PageHeader
        title="Smart Medicine Recall Management"
        description="Automated custody-chain recall tracing, affected organization notifications, recovery tracking, and on-chain recall proof."
        action={
          <div className="flex items-center gap-2 shrink-0">
            {canInitiate && (
              <Button
                variant="danger"
                size="sm"
                className="whitespace-nowrap shrink-0"
                onClick={() => {
                  if (!initForm.batchId && eligibleBatches.length > 0) {
                    setInitForm((f) => ({ ...f, batchId: eligibleBatches[0].id }));
                  }
                  setShowInitiateModal(true);
                }}
              >
                <Plus size={14} className="mr-1.5 shrink-0" /> Initiate Recall
              </Button>
            )}
            <Button variant="secondary" size="sm" onClick={loadData} disabled={loading}>
              <RefreshCw size={14} className={loading ? "animate-spin" : ""} />
            </Button>
          </div>
        }
      />

      {/* KPI Metrics */}
      <div className="grid grid-cols-2 lg:grid-cols-5 gap-4">
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Active Recalls</span>
          <span className="text-h2 font-bold text-danger">{activeRecalls}</span>
        </Card>
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Qty Distributed</span>
          <span className="text-h2 font-bold text-ink">{totalDistributed.toLocaleString()}</span>
        </Card>
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Qty Recovered / Disposed</span>
          <span className="text-h2 font-bold text-emerald-700">{totalRecovered.toLocaleString()}</span>
        </Card>
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Pending Recovery</span>
          <span className="text-h2 font-bold text-amber-700">{totalPending.toLocaleString()}</span>
        </Card>
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Avg Completion</span>
          <span className="text-h2 font-bold text-primary">{avgCompletion}%</span>
        </Card>
      </div>

      {error && <Alert tone="danger">{error}</Alert>}
      {success && <Alert tone="success">{success}</Alert>}

      {/* Filters */}
      <Card>
        <CardBody>
          <div className="grid sm:grid-cols-3 gap-3">
            <div className="relative">
              <Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-ink-muted" />
              <input
                type="text"
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                placeholder="Search recall ID, batch ID, medicine…"
                className="w-full pl-9 pr-3 py-2 bg-canvas border border-border rounded-xs text-small text-ink"
              />
            </div>
            <select
              value={severityFilter}
              onChange={(e) => setSeverityFilter(e.target.value)}
              className="px-3 py-2 bg-canvas border border-border rounded-xs text-small text-ink"
            >
              {SEVERITIES.map((s) => (
                <option key={s} value={s}>Severity: {s}</option>
              ))}
            </select>
            <select
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value)}
              className="px-3 py-2 bg-canvas border border-border rounded-xs text-small text-ink"
            >
              {STATUSES.map((st) => (
                <option key={st} value={st}>Status: {st.replace(/_/g, " ")}</option>
              ))}
            </select>
          </div>
        </CardBody>
      </Card>

      {recalls.length === 0 ? (
        <Card>
          <CardBody>
            <div className="py-12 text-center text-ink-muted">
              <AlertOctagon size={40} className="mx-auto mb-2 opacity-30" />
              <p className="font-medium text-ink">No recall cases found</p>
              <p className="text-small mt-1">
                {canInitiate
                  ? "Use 'Initiate Recall' above to launch a trace-and-recover workflow for any affected batch."
                  : "Any recalls involving batches in your organization's supply chain will appear here."}
              </p>
            </div>
          </CardBody>
        </Card>
      ) : (
        <div className="grid lg:grid-cols-3 gap-6">
          {/* Recall List */}
          <div className="space-y-3">
            {recalls.map((rc) => (
              <button
                key={rc.recallId}
                onClick={() => setSelected(rc)}
                className={`w-full text-left p-4 rounded-xs border transition-colors ${
                  selected?.recallId === rc.recallId
                    ? "bg-danger-tint/30 border-danger"
                    : "bg-surface border-border hover:border-primary/40"
                }`}
              >
                <div className="flex items-center justify-between gap-2 mb-1">
                  <span className="font-mono text-xs font-bold text-ink">{rc.recallId}</span>
                  <span className={`px-2 py-0.5 rounded-full text-[10px] font-bold uppercase ${severityBadge(rc.severity)}`}>
                    {rc.severity}
                  </span>
                </div>
                <p className="text-body font-semibold text-ink">{rc.medicineName}</p>
                <p className="text-xs font-mono text-ink-muted">{rc.batchId}</p>
                <div className="mt-2 flex items-center justify-between text-xs text-ink-muted">
                  <span>{rc.status.replace(/_/g, " ")}</span>
                  <span className="font-semibold text-ink">{rc.completionPercentage}% recovered</span>
                </div>
              </button>
            ))}
          </div>

          {/* Selected Recall Detail */}
          {selected && (
            <div className="lg:col-span-2 min-w-0 space-y-6">
              <Card>
                <CardHeader
                  title={`${selected.recallId} — ${selected.medicineName}`}
                  subtitle={`Batch ${selected.batchId} · Initiated by ${selected.initiatingOrg}`}
                  action={
                    <div className="flex items-center gap-2">
                      <span className={`px-2.5 py-0.5 rounded-full text-xs font-bold uppercase ${severityBadge(selected.severity)}`}>
                        {selected.severity}
                      </span>
                      <span className="px-2.5 py-0.5 rounded-xs text-xs font-medium bg-canvas border border-border text-ink">
                        {selected.status.replace(/_/g, " ")}
                      </span>
                    </div>
                  }
                />
                <CardBody className="space-y-4">
                  <div className="p-3 bg-danger-tint/40 border border-danger/30 rounded-xs space-y-1">
                    <p className="text-xs font-bold uppercase text-danger">Recall Reason</p>
                    <p className="text-small text-ink">{selected.reason}</p>
                    {selected.requiredAction && (
                      <p className="text-xs text-ink-muted pt-1">
                        <strong>Required Action:</strong> {selected.requiredAction}
                      </p>
                    )}
                  </div>

                  {/* Completion Progress */}
                  <div>
                    <div className="flex justify-between text-xs mb-1">
                      <span className="text-ink-muted">
                        Recovery Progress ({selected.recoveredQuantity + selected.disposedQuantity} / {Math.max(selected.distributedQuantity, selected.totalQuantity)} units)
                      </span>
                      <span className="font-bold text-ink">{selected.completionPercentage}%</span>
                    </div>
                    <div className="h-2 rounded-full bg-canvas border border-border overflow-hidden">
                      <div
                        className="h-full bg-emerald-600 transition-all"
                        style={{ width: `${selected.completionPercentage}%` }}
                      />
                    </div>
                  </div>

                  {/* Blockchain Status */}
                  <div className="p-3 bg-canvas border border-border rounded-xs flex flex-wrap items-center justify-between gap-2 text-xs">
                    <div className="flex items-center gap-2">
                      <Link2 size={14} className="text-primary" />
                      <span className="font-medium text-ink">Blockchain Recall Proof:</span>
                      <span
                        className={`px-2 py-0.5 rounded-full font-bold ${
                          selected.blockchainStatus === "CONFIRMED"
                            ? "bg-emerald-50 text-emerald-700"
                            : selected.blockchainStatus === "FAILED"
                            ? "bg-red-50 text-red-700"
                            : "bg-amber-50 text-amber-700"
                        }`}
                      >
                        {selected.blockchainStatus}
                      </span>
                    </div>
                    {selected.blockchainTxHash && (
                      <span className="font-mono text-ink-muted break-all">{selected.blockchainTxHash}</span>
                    )}
                  </div>

                  <div className="flex flex-wrap gap-2 pt-1">
                    <Link to={`/app/batches/${selected.batchId}`}>
                      <Button variant="secondary" size="sm">View Batch</Button>
                    </Link>
                    {myOrgAffectedEntry && !myOrgAffectedEntry.acknowledged && (
                      <Button variant="primary" size="sm" onClick={() => handleAcknowledge(selected.recallId)}>
                        <CheckCircle2 size={14} className="mr-1.5" /> Acknowledge Recall
                      </Button>
                    )}
                    {canInitiate && selected.status !== "CLOSED" && (
                      <Button variant="danger" size="sm" onClick={() => handleCloseRecall(selected.recallId)}>
                        Close Recall Case
                      </Button>
                    )}
                  </div>
                </CardBody>
              </Card>

              {/* Affected Organizations Auto-Detected */}
              <Card>
                <CardHeader
                  title="Auto-Detected Affected Organizations"
                  subtitle="Derived automatically from supply-chain ownership and shipment transfer history"
                />
                <div className="overflow-x-auto">
                  <table className="w-full text-small text-left">
                    <thead className="bg-canvas border-b border-border text-xs text-ink-muted uppercase">
                      <tr>
                        <th className="py-2.5 px-4">Organization</th>
                        <th className="py-2.5 px-4">Role</th>
                        <th className="py-2.5 px-4">Ack</th>
                        <th className="py-2.5 px-4">Recovered / Disposed</th>
                        <th className="py-2.5 px-4">Status</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-border">
                      {(selected.affectedOrganizations || []).map((o) => (
                        <tr key={o.id}>
                          <td className="py-2.5 px-4 font-medium text-ink flex items-center gap-1.5">
                            <Building2 size={13} className="text-ink-muted" /> {o.organizationName}
                          </td>
                          <td className="py-2.5 px-4 text-xs text-ink-muted">{o.roleInChain}</td>
                          <td className="py-2.5 px-4 text-xs">
                            {o.acknowledged ? (
                              <span className="text-emerald-700 font-semibold">Yes</span>
                            ) : (
                              <span className="text-amber-700 font-semibold">Pending</span>
                            )}
                          </td>
                          <td className="py-2.5 px-4 font-mono text-xs text-ink">
                            {o.recoveredUnits} rec · {o.disposedUnits} disp
                          </td>
                          <td className="py-2.5 px-4 text-xs font-medium text-ink">
                            {o.recoveryStatus.replace(/_/g, " ")}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </Card>

              {/* Org Stock Recovery Submission */}
              {myOrgAffectedEntry && selected.status !== "CLOSED" && (
                <Card>
                  <CardHeader
                    title={`Report Recovery / Disposal (${user?.organization})`}
                    subtitle="Submit quarantined, recovered, or safely disposed units for your organization"
                  />
                  <CardBody>
                    <form onSubmit={handleUpdateRecovery} className="space-y-4">
                      <div className="grid sm:grid-cols-4 gap-3">
                        <Input
                          label="Affected Units"
                          type="number"
                          min="0"
                          value={recoveryForm.reportedAffectedUnits}
                          onChange={(e) => setRecoveryForm((f) => ({ ...f, reportedAffectedUnits: e.target.value }))}
                        />
                        <Input
                          label="Recovered Units"
                          type="number"
                          min="0"
                          value={recoveryForm.recoveredUnits}
                          onChange={(e) => setRecoveryForm((f) => ({ ...f, recoveredUnits: e.target.value }))}
                        />
                        <Input
                          label="Disposed Units"
                          type="number"
                          min="0"
                          value={recoveryForm.disposedUnits}
                          onChange={(e) => setRecoveryForm((f) => ({ ...f, disposedUnits: e.target.value }))}
                        />
                        <div className="flex flex-col gap-1.5">
                          <label className="text-label text-ink">Recovery Status</label>
                          <select
                            value={recoveryForm.recoveryStatus}
                            onChange={(e) => setRecoveryForm((f) => ({ ...f, recoveryStatus: e.target.value }))}
                            className="h-10 rounded-xs border border-border px-2.5 text-small text-ink bg-surface"
                          >
                            <option value="ACKNOWLEDGED">Acknowledged</option>
                            <option value="RECOVERY_IN_PROGRESS">Recovery In Progress</option>
                            <option value="RECOVERED">Recovered</option>
                            <option value="DISPOSED">Disposed</option>
                          </select>
                        </div>
                      </div>
                      <Input
                        label="Recovery / Disposal Notes"
                        placeholder="e.g. Quarantined in Bay B and returned via carrier MC-SHIP-..."
                        value={recoveryForm.recoveryNotes}
                        onChange={(e) => setRecoveryForm((f) => ({ ...f, recoveryNotes: e.target.value }))}
                      />
                      <Button type="submit" disabled={submittingRecovery}>
                        {submittingRecovery ? "Saving…" : "Submit Recovery Update"}
                      </Button>
                    </form>
                  </CardBody>
                </Card>
              )}

              {/* Related Shipments */}
              {(selected.relatedShipments || []).length > 0 && (
                <Card>
                  <CardHeader title="Traced Shipments" />
                  <div className="divide-y divide-border">
                    {selected.relatedShipments.map((s) => (
                      <div key={s.transferId} className="p-3.5 flex items-center justify-between text-small">
                        <div className="flex items-center gap-2">
                          <Truck size={14} className="text-primary" />
                          <span className="font-mono font-semibold text-ink">{s.shipmentNumber || s.transferId}</span>
                          <span className="text-ink-muted">{s.fromOrg} → {s.toOrg}</span>
                        </div>
                        <Link to={`/app/transfers/${s.transferId}`} className="text-primary text-xs hover:underline">
                          Inspect ({s.status})
                        </Link>
                      </div>
                    ))}
                  </div>
                </Card>
              )}
            </div>
          )}
        </div>
      )}

      {/* Initiate Recall Modal */}
      {showInitiateModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4">
          <div className="absolute inset-0 bg-ink/40 backdrop-blur-xs" onClick={() => setShowInitiateModal(false)} />
          <div className="relative bg-surface border border-border rounded-xs shadow-2xl max-w-lg w-full p-6 space-y-4">
            <div className="flex items-center justify-between pb-3 border-b border-border">
              <h3 className="text-h3 font-bold text-ink flex items-center gap-2">
                <ShieldAlert size={18} className="text-danger" /> Initiate Smart Medicine Recall
              </h3>
              <button onClick={() => setShowInitiateModal(false)} className="text-ink-muted hover:text-ink">
                <X size={18} />
              </button>
            </div>
            <form onSubmit={handleInitiateSubmit} className="space-y-4">
              <div className="flex flex-col gap-1.5">
                <label className="text-label text-ink">Affected Batch *</label>
                <select
                  value={initForm.batchId}
                  onChange={(e) => setInitForm((f) => ({ ...f, batchId: e.target.value }))}
                  className="h-10 rounded-xs border border-border px-3 text-small text-ink bg-canvas font-mono"
                  required
                >
                  <option value="">-- Select batch --</option>
                  {eligibleBatches.map((b) => (
                    <option key={b.id} value={b.id}>
                      {b.id} — {b.medicineName} ({b.quantity} units)
                    </option>
                  ))}
                </select>
              </div>
              <div className="flex flex-col gap-1.5">
                <label className="text-label text-ink">Severity *</label>
                <select
                  value={initForm.severity}
                  onChange={(e) => setInitForm((f) => ({ ...f, severity: e.target.value }))}
                  className="h-10 rounded-xs border border-border px-3 text-small text-ink bg-canvas"
                >
                  <option value="CRITICAL">CRITICAL (Immediate patient safety risk)</option>
                  <option value="HIGH">HIGH (Contamination / cold-chain breach)</option>
                  <option value="MEDIUM">MEDIUM (Packaging / labeling defect)</option>
                  <option value="LOW">LOW (Precautionary audit)</option>
                </select>
              </div>
              <Input
                label="Recall Reason *"
                placeholder="e.g. Prolonged cold-chain temperature excursion during transit"
                value={initForm.reason}
                onChange={(e) => setInitForm((f) => ({ ...f, reason: e.target.value }))}
                required
              />
              <Input
                label="Required Action"
                value={initForm.requiredAction}
                onChange={(e) => setInitForm((f) => ({ ...f, requiredAction: e.target.value }))}
              />
              <div className="flex justify-end gap-2 pt-2">
                <Button type="button" variant="ghost" onClick={() => setShowInitiateModal(false)}>
                  Cancel
                </Button>
                <Button type="submit" variant="danger" disabled={submittingInit}>
                  {submittingInit ? "Initiating…" : "Confirm & Notify Chain"}
                </Button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
