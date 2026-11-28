import { useCallback, useEffect, useState } from "react";
import {
  TrendingUp,
  Clock,
  AlertTriangle,
  RefreshCw,
  Package,
  CheckCircle2,
  Info,
  Lightbulb,
} from "lucide-react";
import {
  ResponsiveContainer,
  BarChart,
  Bar,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  Legend,
} from "recharts";
import { PageHeader, Card, CardHeader, CardBody } from "../../components/ui";
import { forecastApi } from "../../services/forecastApi";
import { batchApi } from "../../services/batchApi";
import { organizationApi } from "../../services/organizationApi";
import { useAuth, ROLES } from "../../context/AuthContext";

export default function ForecastDashboard() {
  const { user } = useAuth();
  const [tab, setTab] = useState("DEMAND");
  const [demandPredictions, setDemandPredictions] = useState([]);
  const [expiryBatches, setExpiryBatches] = useState([]);
  const [batches, setBatches] = useState([]);
  const [organizations, setOrganizations] = useState([]);
  const [selectedBatchId, setSelectedBatchId] = useState("");
  const [singleBatchExpiry, setSingleBatchExpiry] = useState(null);

  // Filters
  const [medicineFilter, setMedicineFilter] = useState("");
  const [organizationFilter, setOrganizationFilter] = useState("");
  const [forecastDays, setForecastDays] = useState(30);

  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);

  const fetchForecasts = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const promises = [
        forecastApi.getDemandPredictions({
          medicine: medicineFilter.trim() || undefined,
          organizationId: organizationFilter || undefined,
          forecastDays,
        }),
        forecastApi.getHighExpiryRisk(),
        batchApi.list(),
      ];
      if (user?.role === ROLES.ADMIN) {
        promises.push(organizationApi.list().catch(() => []));
      }
      const [demandData, expiryData, allBatches, orgList] = await Promise.all(promises);
      setDemandPredictions(demandData || []);
      setExpiryBatches(expiryData || []);
      setBatches(allBatches || []);
      if (orgList) setOrganizations(orgList);
      if (allBatches && allBatches.length > 0 && !selectedBatchId) {
        setSelectedBatchId(allBatches[0].id);
      }
    } catch (err) {
      setError(err.message || "Failed to load forecast data.");
    } finally {
      setLoading(false);
    }
  }, [medicineFilter, organizationFilter, forecastDays, user?.role, selectedBatchId]);

  useEffect(() => {
    fetchForecasts();
  }, [fetchForecasts]);

  const handlePredictSingleBatch = async (bId) => {
    if (!bId) return;
    try {
      const res = await forecastApi.getExpiryPrediction(bId);
      setSingleBatchExpiry(res);
    } catch (err) {
      console.error("Failed to predict expiry for batch:", err);
    }
  };

  useEffect(() => {
    if (selectedBatchId) {
      handlePredictSingleBatch(selectedBatchId);
    }
  }, [selectedBatchId]);

  const priorityStyle = (p) => {
    switch (p) {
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
        title="AI Demand Forecasting & Inventory Optimization"
        description="Statistical demand regression, stock depletion velocity, and actionable reorder / surplus transfer recommendations."
        action={
          <button
            onClick={fetchForecasts}
            disabled={loading}
            className="flex items-center gap-2 px-3 py-1.5 bg-surface border border-border rounded-xs text-small text-ink hover:bg-canvas"
          >
            <RefreshCw size={14} className={loading ? "animate-spin" : ""} /> Recalculate Models
          </button>
        }
      />

      {/* Tabs */}
      <div className="border-b border-border flex gap-4">
        <button
          onClick={() => setTab("DEMAND")}
          className={`pb-3 text-small font-medium border-b-2 transition-colors flex items-center gap-2 ${
            tab === "DEMAND" ? "border-primary text-primary" : "border-transparent text-ink-muted hover:text-ink"
          }`}
        >
          <TrendingUp size={16} /> Demand & Inventory Optimization
        </button>
        <button
          onClick={() => setTab("EXPIRY")}
          className={`pb-3 text-small font-medium border-b-2 transition-colors flex items-center gap-2 ${
            tab === "EXPIRY" ? "border-primary text-primary" : "border-transparent text-ink-muted hover:text-ink"
          }`}
        >
          <Clock size={16} /> Expiry Loss & Depletion Velocity
        </button>
      </div>

      {error && (
        <div className="p-4 bg-danger/10 border border-danger/20 text-danger rounded-xs text-small">{error}</div>
      )}

      {tab === "DEMAND" && (
        <div className="space-y-6">
          {/* Filters */}
          <Card>
            <CardBody className="grid sm:grid-cols-3 gap-4 items-end">
              <div>
                <label className="block text-xs font-medium text-ink-muted mb-1">Filter Medicine</label>
                <input
                  type="text"
                  value={medicineFilter}
                  onChange={(e) => setMedicineFilter(e.target.value)}
                  placeholder="e.g. Insulin, Paracetamol…"
                  className="w-full px-3 py-1.5 bg-canvas border border-border rounded-xs text-small text-ink"
                />
              </div>

              {user?.role === ROLES.ADMIN ? (
                <div>
                  <label className="block text-xs font-medium text-ink-muted mb-1">Organization Scope</label>
                  <select
                    value={organizationFilter}
                    onChange={(e) => setOrganizationFilter(e.target.value)}
                    className="w-full px-3 py-1.5 bg-canvas border border-border rounded-xs text-small text-ink"
                  >
                    <option value="">All Network Organizations</option>
                    {organizations.map((org) => (
                      <option key={org.id} value={org.id}>
                        {org.name} ({org.type})
                      </option>
                    ))}
                  </select>
                </div>
              ) : (
                <div>
                  <label className="block text-xs font-medium text-ink-muted mb-1">Organization Scope</label>
                  <input
                    type="text"
                    value={user?.organization || ""}
                    disabled
                    className="w-full px-3 py-1.5 bg-canvas border border-border rounded-xs text-small text-ink-muted"
                  />
                </div>
              )}

              <div>
                <label className="block text-xs font-medium text-ink-muted mb-1">Forecast Period</label>
                <select
                  value={forecastDays}
                  onChange={(e) => setForecastDays(Number(e.target.value))}
                  className="w-full px-3 py-1.5 bg-canvas border border-border rounded-xs text-small text-ink"
                >
                  <option value={7}>7-Day Horizon</option>
                  <option value={14}>14-Day Horizon</option>
                  <option value={30}>30-Day Horizon</option>
                  <option value={60}>60-Day Horizon</option>
                  <option value={90}>90-Day Horizon</option>
                </select>
              </div>
            </CardBody>
          </Card>

          {demandPredictions.length === 0 ? (
            <Card>
              <CardBody>
                <div className="py-16 text-center text-ink-muted">
                  <Package size={44} className="mx-auto mb-3 opacity-30 text-primary" />
                  <p className="font-semibold text-ink text-body">No Matching Medicine Forecasts</p>
                  <p className="text-small mt-1 max-w-md mx-auto">
                    Create medicine batches or adjust your filter to view inventory optimization insights.
                  </p>
                </div>
              </CardBody>
            </Card>
          ) : (
            demandPredictions.map((dp) => (
              <Card key={dp.id || dp.medicineName}>
                <div className="p-6 space-y-5">
                  <div className="flex flex-wrap items-start justify-between gap-4">
                    <div>
                      <div className="flex flex-wrap items-center gap-2">
                        <h3 className="text-h3 font-bold text-ink">{dp.medicineName}</h3>
                        {dp.shortageRisk && (
                          <span className="px-2.5 py-0.5 rounded-full text-xs font-bold bg-danger text-white flex items-center gap-1">
                            <AlertTriangle size={12} /> SHORTAGE RISK
                          </span>
                        )}
                        {dp.overstockRisk && (
                          <span className="px-2.5 py-0.5 rounded-full text-xs font-bold bg-warning text-ink">
                            OVERSTOCK RISK
                          </span>
                        )}
                        {!dp.shortageRisk && !dp.overstockRisk && dp.hasSufficientData && (
                          <span className="px-2.5 py-0.5 rounded-full text-xs font-bold bg-success-tint text-success flex items-center gap-1">
                            <CheckCircle2 size={12} /> Balanced Stock
                          </span>
                        )}
                        <span className="px-2 py-0.5 rounded-xs text-[11px] font-mono bg-canvas border border-border text-ink-muted">
                          Trend: {dp.trendDirection || "STABLE"}
                        </span>
                      </div>
                      <p className="text-small text-ink-muted mt-1">
                        Inventory ({dp.organizationName || user?.organization}):{" "}
                        <strong className="text-ink">{dp.currentStock.toLocaleString()} units</strong>
                        {dp.daysOfSupply != null && <> · Cover: <strong className="text-ink">~{dp.daysOfSupply} days</strong></>}
                        {dp.expiringSoonUnits > 0 && <> · <strong className="text-amber-700">{dp.expiringSoonUnits.toLocaleString()} expiring &lt;60d</strong></>}
                      </p>
                    </div>

                    <div className="text-right text-xs text-ink-muted">
                      <div>Model: <span className="font-mono text-ink">{dp.modelType}</span></div>
                      <div>Confidence: <span className="font-semibold text-ink">{(dp.confidence * 100).toFixed(0)}%</span></div>
                    </div>
                  </div>

                  {/* Explanation & Data Provenance */}
                  <div className={`p-3.5 rounded-xs text-small border ${!dp.hasSufficientData ? "bg-amber-50 border-amber-200 text-amber-900" : "bg-primary-tint/25 border-primary/20 text-ink"}`}>
                    <p>{dp.explanation}</p>
                    {dp.dataUsedSummary && (
                      <p className="text-xs opacity-80 mt-1 flex items-center gap-1.5">
                        <Info size={13} /> <span>{dp.dataUsedSummary}</span>
                      </p>
                    )}
                  </div>

                  {/* Forecast KPIs */}
                  <div className="grid grid-cols-2 md:grid-cols-5 gap-3">
                    <div className="p-3 bg-canvas border border-border rounded-xs">
                      <span className="text-xs text-ink-muted block">7-Day Demand</span>
                      <span className="text-body font-bold text-ink">{dp.hasSufficientData ? dp.predictedDemand7d.toLocaleString() : "—"}</span>
                    </div>
                    <div className="p-3 bg-canvas border border-border rounded-xs">
                      <span className="text-xs text-ink-muted block">30-Day Demand</span>
                      <span className="text-body font-bold text-ink">{dp.hasSufficientData ? dp.predictedDemand30d.toLocaleString() : "—"}</span>
                    </div>
                    <div className="p-3 bg-canvas border border-border rounded-xs">
                      <span className="text-xs text-ink-muted block">90-Day Demand</span>
                      <span className="text-body font-bold text-ink">{dp.hasSufficientData ? dp.predictedDemand90d.toLocaleString() : "—"}</span>
                    </div>
                    <div className="p-3 bg-canvas border border-border rounded-xs">
                      <span className="text-xs text-ink-muted block">Recommended Stock</span>
                      <span className="text-body font-bold text-primary">{dp.recommendedStock.toLocaleString()}</span>
                    </div>
                    <div className="p-3 bg-canvas border border-border rounded-xs">
                      <span className="text-xs text-ink-muted block">{dp.surplusQuantity > 0 ? "Est. Surplus" : "Reorder Qty"}</span>
                      <span className={`text-body font-bold ${dp.reorderQuantity > 0 ? "text-danger" : "text-ink"}`}>
                        {dp.surplusQuantity > 0 ? `${dp.surplusQuantity.toLocaleString()} units` : `${dp.reorderQuantity.toLocaleString()} units`}
                      </span>
                    </div>
                  </div>

                  {/* Actual vs Predicted Chart */}
                  {dp.series && dp.series.length > 0 && (
                    <div>
                      <p className="text-xs font-semibold text-ink-muted uppercase mb-2">Actual Movement vs Predicted Demand</p>
                      <div className="h-52 w-full">
                        <ResponsiveContainer width="100%" height="100%">
                          <BarChart data={dp.series}>
                            <CartesianGrid vertical={false} stroke="#e2e8f0" />
                            <XAxis dataKey="label" tick={{ fontSize: 11, fill: "#64748b" }} />
                            <YAxis tick={{ fontSize: 11, fill: "#64748b" }} />
                            <Tooltip />
                            <Legend wrapperStyle={{ fontSize: 12 }} />
                            <Bar dataKey="actualDemand" name="Observed Units" fill="#0f766e" radius={[3, 3, 0, 0]} />
                            <Bar dataKey="predictedDemand" name="Predicted Demand" fill="#2563eb" radius={[3, 3, 0, 0]} />
                          </BarChart>
                        </ResponsiveContainer>
                      </div>
                    </div>
                  )}

                  {/* Actionable Inventory Recommendations */}
                  {dp.recommendations && dp.recommendations.length > 0 && (
                    <div className="space-y-2 pt-2 border-t border-border">
                      <p className="text-xs font-semibold text-ink uppercase flex items-center gap-1.5">
                        <Lightbulb size={14} className="text-amber-600" /> Inventory Optimization Actions
                      </p>
                      <div className="grid md:grid-cols-2 gap-3">
                        {dp.recommendations.map((rec, idx) => (
                          <div key={idx} className="p-3.5 bg-canvas border border-border rounded-xs space-y-1">
                            <div className="flex items-center justify-between gap-2">
                              <span className="text-small font-semibold text-ink">{rec.title}</span>
                              <span className={`px-2 py-0.5 rounded-full text-[10px] font-bold uppercase ${priorityStyle(rec.priority)}`}>
                                {rec.priority}
                              </span>
                            </div>
                            <p className="text-xs text-ink-muted">{rec.rationale}</p>
                            {rec.suggestedUnits > 0 && (
                              <p className="text-[11px] font-mono text-primary">
                                Suggested quantity: {rec.suggestedUnits.toLocaleString()} units ({rec.actionType})
                              </p>
                            )}
                          </div>
                        ))}
                      </div>
                    </div>
                  )}
                </div>
              </Card>
            ))
          )}
        </div>
      )}

      {tab === "EXPIRY" && (
        <div className="space-y-6">
          <Card>
            <CardHeader
              title="Batch Expiry & Depletion Velocity Evaluator"
              description="Evaluates empirical burn rate against remaining shelf-life days to project unused expiry inventory."
            />
            <CardBody>
              <div className="flex flex-wrap items-center gap-3 mb-6">
                <label htmlFor="expBatchSelect" className="text-small font-medium text-ink">Select Batch:</label>
                <select
                  id="expBatchSelect"
                  value={selectedBatchId}
                  onChange={(e) => setSelectedBatchId(e.target.value)}
                  className="px-3 py-1.5 bg-canvas border border-border rounded-xs text-small text-ink font-mono"
                >
                  <option value="">-- Select Batch --</option>
                  {batches.map((b) => (
                    <option key={b.id} value={b.id}>
                      {b.id} — {b.medicineName} ({b.quantity} units)
                    </option>
                  ))}
                </select>
                <button
                  onClick={() => handlePredictSingleBatch(selectedBatchId)}
                  disabled={!selectedBatchId}
                  className="px-3 py-1.5 bg-primary text-white rounded-xs text-small font-medium disabled:opacity-50"
                >
                  Evaluate Expiry Risk
                </button>
              </div>

              {singleBatchExpiry && (
                <div className="p-5 bg-canvas border border-border rounded-xs space-y-4">
                  <div className="flex flex-wrap items-center justify-between gap-4">
                    <div>
                      <span className="font-mono text-xs px-2 py-0.5 rounded-xs bg-surface border border-border text-primary font-bold">
                        {singleBatchExpiry.batchId}
                      </span>
                      <h4 className="text-h3 font-bold text-ink mt-2">
                        {singleBatchExpiry.daysToExpiry} Days Remaining to Expiry
                      </h4>
                    </div>
                    <span
                      className={`px-3 py-1 rounded-full text-xs font-bold uppercase ${
                        singleBatchExpiry.riskLevel === "CRITICAL" || singleBatchExpiry.riskLevel === "HIGH"
                          ? "bg-danger text-white"
                          : singleBatchExpiry.riskLevel === "MEDIUM"
                          ? "bg-warning text-ink"
                          : "bg-success text-white"
                      }`}
                    >
                      {singleBatchExpiry.riskLevel} EXPIRY RISK
                    </span>
                  </div>
                  <p className="text-small text-ink leading-relaxed">{singleBatchExpiry.explanation}</p>
                  <div className="grid grid-cols-2 md:grid-cols-4 gap-3 pt-2">
                    <div className="p-3 bg-surface border border-border rounded-xs">
                      <span className="text-xs text-ink-muted block">Current Quantity</span>
                      <span className="text-body font-bold text-ink">{(singleBatchExpiry.currentQuantity ?? 0).toLocaleString()} units</span>
                    </div>
                    <div className="p-3 bg-surface border border-border rounded-xs">
                      <span className="text-xs text-ink-muted block">Daily Depletion Rate</span>
                      <span className="text-body font-bold text-ink">{Number(singleBatchExpiry.dailyBurnRate ?? 0).toFixed(1)} units/day</span>
                    </div>
                    <div className="p-3 bg-surface border border-border rounded-xs">
                      <span className="text-xs text-ink-muted block">Projected Movement</span>
                      <span className="text-body font-bold text-ink">{(singleBatchExpiry.predictedMovement ?? 0).toLocaleString()} units</span>
                    </div>
                    <div className="p-3 bg-surface border border-border rounded-xs">
                      <span className="text-xs text-ink-muted block">Est. Unused at Expiry</span>
                      <span className="text-body font-bold text-danger">
                        {(singleBatchExpiry.estimatedRemaining ?? 0).toLocaleString()} ({singleBatchExpiry.remainingPercentage ?? 0}%)
                      </span>
                    </div>
                  </div>
                </div>
              )}
            </CardBody>
          </Card>

          <Card>
            <CardHeader
              title="High Expiry Risk Batches"
              description="Batches flagged with HIGH expiry waste risk across your authorized inventory."
            />
            <CardBody>
              {expiryBatches.length === 0 ? (
                <p className="text-small text-ink-muted">
                  No batches are currently flagged as high expiry risk. Evaluate any batch above to inspect its depletion velocity.
                </p>
              ) : (
                <div className="grid md:grid-cols-2 gap-4">
                  {expiryBatches.map((item) => (
                    <div key={item.id || item.batchId} className="p-4 bg-canvas border border-danger/30 rounded-xs space-y-2">
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-mono text-small font-bold text-ink">{item.batchId}</span>
                        <span className="px-2 py-0.5 rounded-full text-xs font-bold bg-danger text-white">{item.riskLevel} RISK</span>
                      </div>
                      <p className="text-xs text-ink-muted">
                        {item.daysToExpiry} days to expiry · Est. unused {(item.estimatedRemaining ?? 0).toLocaleString()} units ({item.remainingPercentage ?? 0}%)
                      </p>
                      <p className="text-xs text-ink">{item.explanation}</p>
                    </div>
                  ))}
                </div>
              )}
            </CardBody>
          </Card>
        </div>
      )}
    </div>
  );
}
