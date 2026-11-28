import { useCallback, useEffect, useState } from "react";
import {
  Thermometer,
  AlertTriangle,
  RefreshCw,
  Clock,
  MapPin,
  CheckCircle2,
  Send,
  Flame,
  Snowflake,
  Play,
  Pause,
  Square,
  RotateCcw,
  Droplets,
  Cpu,
  Sliders,
  Check,
} from "lucide-react";
import {
  ResponsiveContainer,
  LineChart,
  Line,
  XAxis,
  YAxis,
  Tooltip,
  CartesianGrid,
  ReferenceLine,
} from "recharts";
import { PageHeader, Card, CardHeader, CardBody, Button } from "../../components/ui";
import { coldChainApi } from "../../services/coldChainApi";
import { batchApi } from "../../services/batchApi";
import { useEventSource } from "../../hooks/useEventSource";

export default function ColdChainMonitoring() {
  const [batches, setBatches] = useState([]);
  const [selectedBatchId, setSelectedBatchId] = useState("");
  const [timeRangeHours, setTimeRangeHours] = useState("");
  const [readings, setReadings] = useState([]);
  const [alerts, setAlerts] = useState([]);
  const [summary, setSummary] = useState(null);
  const [simulation, setSimulation] = useState(null);
  const [loading, setLoading] = useState(false);
  const [simBusy, setSimBusy] = useState(false);
  const [error, setError] = useState(null);
  const [statusMsg, setStatusMsg] = useState(null);

  // Editable thresholds
  const [thresholdForm, setThresholdForm] = useState({
    medicineCategory: "COLD_CHAIN_STANDARD",
    minTemp: "2.0",
    maxTemp: "8.0",
    minHumidity: "30.0",
    maxHumidity: "65.0",
  });
  const [intervalSec, setIntervalSec] = useState("8");

  // Manual simulated injection
  const [inputTemp, setInputTemp] = useState("4.5");
  const [inputHum, setInputHum] = useState("52.0");
  const [inputDevice, setInputDevice] = useState("SIM-IOT-01");
  const [inputLocation, setInputLocation] = useState("Simulated Transit Node");
  const [submittingReading, setSubmittingReading] = useState(false);

  useEffect(() => {
    async function loadBatches() {
      try {
        const data = await batchApi.list();
        setBatches(data || []);
        if (data && data.length > 0) {
          setSelectedBatchId(data[0].id);
        }
      } catch (err) {
        console.error("Failed to load batches:", err);
      }
    }
    loadBatches();
  }, []);

  const fetchTelemetry = useCallback(async (batchId) => {
    if (!batchId) return;
    setLoading(true);
    setError(null);
    try {
      const hoursParam = timeRangeHours ? Number(timeRangeHours) : undefined;
      const [readingsData, alertsData, summaryData, simData] = await Promise.all([
        coldChainApi.getReadings(batchId, hoursParam),
        coldChainApi.getAlerts(batchId),
        coldChainApi.getSummary(batchId),
        coldChainApi.getSimulation(batchId),
      ]);
      setReadings(readingsData || []);
      setAlerts(alertsData || []);
      setSummary(summaryData);
      setSimulation(simData);
      if (summaryData) {
        setThresholdForm({
          medicineCategory: summaryData.medicineCategory || "COLD_CHAIN_STANDARD",
          minTemp: String(summaryData.minTemp ?? 2.0),
          maxTemp: String(summaryData.maxTemp ?? 8.0),
          minHumidity: String(summaryData.minHumidity ?? 30.0),
          maxHumidity: String(summaryData.maxHumidity ?? 65.0),
        });
      }
      if (simData?.intervalSeconds) {
        setIntervalSec(String(simData.intervalSeconds));
      }
    } catch (err) {
      setError(err.message || "Failed to load telemetry data.");
    } finally {
      setLoading(false);
    }
  }, [timeRangeHours]);

  useEffect(() => {
    if (selectedBatchId) {
      fetchTelemetry(selectedBatchId);
    }
  }, [selectedBatchId, fetchTelemetry]);

  const { isConnected } = useEventSource({
    COLD_CHAIN_READING: (newReading) => {
      if (newReading.batchId === selectedBatchId) {
        setReadings((prev) => [...prev.slice(-299), newReading]);
        coldChainApi.getSummary(selectedBatchId).then(setSummary).catch(() => {});
      }
    },
    COLD_CHAIN_ALERT: (newAlert) => {
      if (newAlert.batchId === selectedBatchId) {
        setAlerts((prev) => {
          const exists = prev.some((a) => a.id === newAlert.id);
          return exists ? prev.map((a) => (a.id === newAlert.id ? newAlert : a)) : [newAlert, ...prev];
        });
      }
    },
    COLD_CHAIN_ALERT_UPDATED: (updated) => {
      if (updated.batchId === selectedBatchId) {
        setAlerts((prev) => prev.map((a) => (a.id === updated.id ? updated : a)));
      }
    },
    SIMULATION_UPDATED: (updatedSim) => {
      if (updatedSim.batchId === selectedBatchId) {
        setSimulation(updatedSim);
      }
    },
  });

  const handleSimAction = async (actionFn, label) => {
    if (!selectedBatchId) return;
    setSimBusy(true);
    setError(null);
    try {
      const simRes = await actionFn();
      setSimulation(simRes);
      setStatusMsg(`Simulator: ${label} (${simRes.conditionMode} mode)`);
      await fetchTelemetry(selectedBatchId);
    } catch (err) {
      setError(err.message || "Simulation command failed.");
    } finally {
      setSimBusy(false);
    }
  };

  const handleUpdateThresholds = async (e) => {
    e.preventDefault();
    if (!selectedBatchId) return;
    setSimBusy(true);
    setError(null);
    try {
      const updated = await coldChainApi.updateThresholds(selectedBatchId, {
        medicineCategory: thresholdForm.medicineCategory,
        minTemp: parseFloat(thresholdForm.minTemp),
        maxTemp: parseFloat(thresholdForm.maxTemp),
        minHumidity: parseFloat(thresholdForm.minHumidity),
        maxHumidity: parseFloat(thresholdForm.maxHumidity),
      });
      setSummary(updated);
      setStatusMsg("Updated cold-chain safe operating ranges for " + selectedBatchId);
      await fetchTelemetry(selectedBatchId);
    } catch (err) {
      setError(err.message || "Failed to update thresholds.");
    } finally {
      setSimBusy(false);
    }
  };

  const handleAlertStatus = async (alertId, nextStatus) => {
    try {
      const updated = await coldChainApi.updateAlertStatus(alertId, nextStatus);
      setAlerts((prev) => prev.map((a) => (a.id === alertId ? updated : a)));
    } catch (err) {
      setError(err.message || "Could not update alert status.");
    }
  };

  const handleManualReadingSubmit = async (e) => {
    e.preventDefault();
    if (!selectedBatchId) return;
    const temp = parseFloat(inputTemp);
    if (isNaN(temp)) {
      setError("Please enter a valid temperature.");
      return;
    }
    setSubmittingReading(true);
    setError(null);
    try {
      const res = await coldChainApi.recordReading({
        batchId: selectedBatchId,
        deviceId: inputDevice || "SIM-IOT-01",
        temperature: temp,
        humidity: inputHum ? parseFloat(inputHum) : 50.0,
        location: inputLocation || "Simulated Transit Node",
        shipmentNumber: summary?.shipmentNumber || null,
        simulated: true,
      });
      setStatusMsg(`Recorded simulated reading: ${res.temperature}°C / ${res.humidity ?? "—"}% (${res.sensorStatus})`);
      await fetchTelemetry(selectedBatchId);
    } catch (err) {
      setError(err.message || "Failed to record reading.");
    } finally {
      setSubmittingReading(false);
    }
  };

  const minT = summary?.minTemp ?? 2.0;
  const maxT = summary?.maxTemp ?? 8.0;
  const minH = summary?.minHumidity ?? 30.0;
  const maxH = summary?.maxHumidity ?? 65.0;

  const chartData = readings.map((r) => ({
    time: new Date(r.recordedAt).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", second: "2-digit" }),
    temperature: r.temperature,
    humidity: r.humidity,
  }));

  const overallStatus = summary?.overallStatus || "SAFE";
  const statusBadgeClass =
    overallStatus === "CRITICAL"
      ? "bg-danger text-white"
      : overallStatus === "WARNING"
      ? "bg-amber-100 text-amber-900 border border-amber-300"
      : "bg-emerald-50 text-emerald-700 border border-emerald-200";

  return (
    <div className="space-y-6">
      <PageHeader
        title="Simulated IoT Cold-Chain Monitoring"
        description="100% software-based cold-chain sensor engine simulating shipment temperature & humidity telemetry with AI breach evaluation."
        action={
          <div className="flex flex-wrap items-center gap-2">
            <span className="px-2.5 py-1 rounded-full text-xs font-bold uppercase bg-sky-50 text-sky-800 border border-sky-200 flex items-center gap-1.5">
              <Cpu size={13} /> Software Simulated IoT
            </span>
            <div
              className={`flex items-center gap-2 px-3 py-1 rounded-full text-xs font-medium border ${
                isConnected
                  ? "bg-emerald-50 text-emerald-700 border-emerald-200"
                  : "bg-amber-50 text-amber-700 border-amber-200"
              }`}
            >
              <span className={`w-2 h-2 rounded-full ${isConnected ? "bg-emerald-500 animate-pulse" : "bg-amber-500"}`} />
              {isConnected ? "Live SSE Connected" : "Connecting…"}
            </div>
            <button
              onClick={() => fetchTelemetry(selectedBatchId)}
              disabled={loading || !selectedBatchId}
              className="flex items-center gap-1.5 px-3 py-1.5 bg-surface border border-border rounded-xs text-small text-ink hover:bg-canvas"
            >
              <RefreshCw size={14} className={loading ? "animate-spin" : ""} /> Refresh
            </button>
          </div>
        }
      />

      {/* Batch & Time Filter */}
      <div className="p-4 bg-surface border border-border rounded-xs flex flex-wrap items-center justify-between gap-4">
        <div className="flex flex-wrap items-center gap-3">
          <label htmlFor="batchSelect" className="text-small font-medium text-ink">Batch:</label>
          <select
            id="batchSelect"
            value={selectedBatchId}
            onChange={(e) => setSelectedBatchId(e.target.value)}
            className="px-3 py-1.5 bg-canvas border border-border rounded-xs text-small text-ink font-mono"
          >
            {batches.map((b) => (
              <option key={b.id} value={b.id}>
                {b.id} — {b.medicineName} ({b.status})
              </option>
            ))}
          </select>

          <label htmlFor="rangeSelect" className="text-small font-medium text-ink ml-2">Window:</label>
          <select
            id="rangeSelect"
            value={timeRangeHours}
            onChange={(e) => setTimeRangeHours(e.target.value)}
            className="px-3 py-1.5 bg-canvas border border-border rounded-xs text-small text-ink"
          >
            <option value="">All Recorded</option>
            <option value="1">Last 1 Hour</option>
            <option value="6">Last 6 Hours</option>
            <option value="24">Last 24 Hours</option>
          </select>
        </div>

        <div className="flex items-center gap-3 text-xs text-ink-muted">
          {summary?.shipmentNumber && (
            <span className="font-mono bg-canvas px-2 py-1 rounded-xs border border-border text-ink">
              Shipment: {summary.shipmentNumber} ({summary.shipmentStatus})
            </span>
          )}
          <span className={`px-2.5 py-1 rounded-full text-xs font-bold uppercase ${statusBadgeClass}`}>
            {overallStatus}
          </span>
        </div>
      </div>

      {/* Live Status Summary Cards */}
      <div className="grid grid-cols-2 lg:grid-cols-5 gap-4">
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Simulated Temp</span>
          <span className={`text-h2 font-bold ${summary?.latestTemperature != null && (summary.latestTemperature < minT || summary.latestTemperature > maxT) ? "text-danger" : "text-ink"}`}>
            {summary?.latestTemperature != null ? `${summary.latestTemperature.toFixed(1)}°C` : "—"}
          </span>
          <span className="text-[11px] text-ink-muted block mt-1">Safe: {minT}°C – {maxT}°C</span>
        </Card>
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Simulated Humidity</span>
          <span className={`text-h2 font-bold ${summary?.latestHumidity != null && (summary.latestHumidity < minH || summary.latestHumidity > maxH) ? "text-amber-700" : "text-ink"}`}>
            {summary?.latestHumidity != null ? `${summary.latestHumidity.toFixed(1)}%` : "—"}
          </span>
          <span className="text-[11px] text-ink-muted block mt-1">Safe: {minH}% – {maxH}% RH</span>
        </Card>
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Time Outside Range</span>
          <span className="text-h2 font-bold text-ink">{summary?.totalExcursionMinutes ?? 0} min</span>
          <span className="text-[11px] text-ink-muted block mt-1">{summary?.breachReadings ?? 0} breach reading(s)</span>
        </Card>
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Active Alerts</span>
          <span className="text-h2 font-bold text-danger">{summary?.activeAlertsCount ?? 0}</span>
          <span className="text-[11px] text-ink-muted block mt-1">{summary?.totalReadings ?? 0} total readings</span>
        </Card>
        <Card className="p-4">
          <span className="text-xs text-ink-muted block">Last Updated</span>
          <span className="text-body font-semibold text-ink block mt-1">
            {summary?.lastUpdatedAt ? new Date(summary.lastUpdatedAt).toLocaleTimeString() : "Waiting"}
          </span>
          <span className="text-[11px] text-ink-muted truncate block mt-1" title={summary?.currentLocation || ""}>
            {summary?.currentLocation || summary?.currentOwner || "Storage"}
          </span>
        </Card>
      </div>

      {statusMsg && (
        <div className="p-3 bg-emerald-50 border border-emerald-200 text-emerald-800 rounded-xs text-small flex items-center justify-between">
          <span>{statusMsg}</span>
          <button onClick={() => setStatusMsg(null)} className="text-xs font-medium hover:underline">Dismiss</button>
        </div>
      )}
      {error && (
        <div className="p-3 bg-danger/10 border border-danger/20 text-danger rounded-xs text-small">{error}</div>
      )}

      {/* Backend Simulation Engine Controls & Safe Range Config */}
      <div className="grid lg:grid-cols-2 gap-6">
        <Card>
          <CardHeader
            title="Software IoT Sensor Simulator Controls"
            description="Persisted backend simulator (all generated telemetry is explicitly flagged SIMULATED)."
            action={
              <span className="px-2 py-0.5 rounded-xs text-xs font-mono font-bold bg-canvas border border-border text-ink">
                {simulation?.status || "STOPPED"} · {simulation?.conditionMode || "NORMAL"}
              </span>
            }
          />
          <CardBody className="space-y-4">
            <div className="flex flex-wrap gap-2">
              {simulation?.status !== "RUNNING" && simulation?.status !== "PAUSED" && (
                <Button
                  variant="primary"
                  size="sm"
                  disabled={simBusy || !selectedBatchId}
                  onClick={() =>
                    handleSimAction(
                      () => coldChainApi.startSimulation(selectedBatchId, {
                        conditionMode: simulation?.conditionMode || "NORMAL",
                        intervalSeconds: Number(intervalSec) || 8,
                      }),
                      "Started Simulation"
                    )
                  }
                >
                  <Play size={14} className="mr-1.5" /> Start Simulation
                </Button>
              )}
              {simulation?.status === "RUNNING" && (
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={simBusy}
                  onClick={() => handleSimAction(() => coldChainApi.pauseSimulation(selectedBatchId), "Paused")}
                >
                  <Pause size={14} className="mr-1.5" /> Pause
                </Button>
              )}
              {simulation?.status === "PAUSED" && (
                <Button
                  variant="primary"
                  size="sm"
                  disabled={simBusy}
                  onClick={() => handleSimAction(() => coldChainApi.resumeSimulation(selectedBatchId), "Resumed")}
                >
                  <Play size={14} className="mr-1.5" /> Resume
                </Button>
              )}
              {(simulation?.status === "RUNNING" || simulation?.status === "PAUSED") && (
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={simBusy}
                  onClick={() => handleSimAction(() => coldChainApi.stopSimulation(selectedBatchId), "Stopped")}
                >
                  <Square size={14} className="mr-1.5" /> Stop
                </Button>
              )}
              <Button
                variant="ghost"
                size="sm"
                disabled={simBusy || !selectedBatchId}
                onClick={() => handleSimAction(() => coldChainApi.resetSimulation(selectedBatchId), "Reset")}
              >
                <RotateCcw size={14} className="mr-1.5" /> Reset
              </Button>
            </div>

            <div className="pt-2 border-t border-border">
              <p className="text-xs font-semibold text-ink-muted uppercase mb-2">Condition Scenarios (Live Switch)</p>
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                <button
                  type="button"
                  disabled={simBusy || !selectedBatchId}
                  onClick={() => handleSimAction(() => coldChainApi.setSimulationMode(selectedBatchId, "NORMAL"), "Normal Mode")}
                  className="px-2.5 py-2 rounded-xs text-xs font-medium bg-emerald-50 text-emerald-800 border border-emerald-200 hover:bg-emerald-100 flex items-center justify-center gap-1"
                >
                  <CheckCircle2 size={13} /> Normal
                </button>
                <button
                  type="button"
                  disabled={simBusy || !selectedBatchId}
                  onClick={() => handleSimAction(() => coldChainApi.setSimulationMode(selectedBatchId, "TEMP_BREACH"), "Temp Breach")}
                  className="px-2.5 py-2 rounded-xs text-xs font-medium bg-amber-50 text-amber-800 border border-amber-200 hover:bg-amber-100 flex items-center justify-center gap-1"
                >
                  <Flame size={13} /> Temp Breach
                </button>
                <button
                  type="button"
                  disabled={simBusy || !selectedBatchId}
                  onClick={() => handleSimAction(() => coldChainApi.setSimulationMode(selectedBatchId, "HUMIDITY_BREACH"), "Humidity Breach")}
                  className="px-2.5 py-2 rounded-xs text-xs font-medium bg-sky-50 text-sky-800 border border-sky-200 hover:bg-sky-100 flex items-center justify-center gap-1"
                >
                  <Droplets size={13} /> Humidity
                </button>
                <button
                  type="button"
                  disabled={simBusy || !selectedBatchId}
                  onClick={() => handleSimAction(() => coldChainApi.setSimulationMode(selectedBatchId, "CRITICAL"), "Critical Excursion")}
                  className="px-2.5 py-2 rounded-xs text-xs font-medium bg-red-50 text-red-800 border border-red-200 hover:bg-red-100 flex items-center justify-center gap-1"
                >
                  <AlertTriangle size={13} /> Critical
                </button>
              </div>
            </div>

            <p className="text-xs text-ink-muted">
              {summary?.conditionSummary}
            </p>
          </CardBody>
        </Card>

        {/* Configurable Storage Ranges */}
        <Card>
          <CardHeader
            title="Configurable Storage Operating Ranges"
            description="Customize permissible temperature & humidity thresholds per medicine batch category."
          />
          <CardBody>
            <form onSubmit={handleUpdateThresholds} className="space-y-3">
              <div className="grid sm:grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-medium text-ink mb-1">Storage Category</label>
                  <select
                    value={thresholdForm.medicineCategory}
                    onChange={(e) => {
                      const cat = e.target.value;
                      if (cat === "ULTRA_COLD_VACCINE") {
                        setThresholdForm({ medicineCategory: cat, minTemp: "-80", maxTemp: "-60", minHumidity: "20", maxHumidity: "55" });
                      } else if (cat === "FROZEN_BIOLOGIC") {
                        setThresholdForm({ medicineCategory: cat, minTemp: "-25", maxTemp: "-15", minHumidity: "25", maxHumidity: "60" });
                      } else if (cat === "AMBIENT_CONTROLLED") {
                        setThresholdForm({ medicineCategory: cat, minTemp: "15", maxTemp: "25", minHumidity: "30", maxHumidity: "60" });
                      } else {
                        setThresholdForm({ medicineCategory: cat, minTemp: "2", maxTemp: "8", minHumidity: "30", maxHumidity: "65" });
                      }
                    }}
                    className="w-full px-2.5 py-1.5 bg-canvas border border-border rounded-xs text-small text-ink"
                  >
                    <option value="COLD_CHAIN_STANDARD">Standard Cold Chain (2°C – 8°C)</option>
                    <option value="ULTRA_COLD_VACCINE">Ultra-Cold Vaccine (-80°C – -60°C)</option>
                    <option value="FROZEN_BIOLOGIC">Frozen Biologic (-25°C – -15°C)</option>
                    <option value="AMBIENT_CONTROLLED">Ambient Controlled (15°C – 25°C)</option>
                  </select>
                </div>
                <div>
                  <label className="block text-xs font-medium text-ink mb-1">Sampling Interval (sec)</label>
                  <input
                    type="number"
                    min="5"
                    max="60"
                    value={intervalSec}
                    onChange={(e) => setIntervalSec(e.target.value)}
                    className="w-full px-2.5 py-1.5 bg-canvas border border-border rounded-xs text-small text-ink font-mono"
                  />
                </div>
              </div>

              <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
                <div>
                  <label className="block text-xs text-ink-muted mb-1">Min Temp (°C)</label>
                  <input
                    type="number"
                    step="0.5"
                    value={thresholdForm.minTemp}
                    onChange={(e) => setThresholdForm((f) => ({ ...f, minTemp: e.target.value }))}
                    className="w-full px-2.5 py-1.5 bg-canvas border border-border rounded-xs text-small text-ink font-mono"
                  />
                </div>
                <div>
                  <label className="block text-xs text-ink-muted mb-1">Max Temp (°C)</label>
                  <input
                    type="number"
                    step="0.5"
                    value={thresholdForm.maxTemp}
                    onChange={(e) => setThresholdForm((f) => ({ ...f, maxTemp: e.target.value }))}
                    className="w-full px-2.5 py-1.5 bg-canvas border border-border rounded-xs text-small text-ink font-mono"
                  />
                </div>
                <div>
                  <label className="block text-xs text-ink-muted mb-1">Min Hum (%)</label>
                  <input
                    type="number"
                    step="1"
                    value={thresholdForm.minHumidity}
                    onChange={(e) => setThresholdForm((f) => ({ ...f, minHumidity: e.target.value }))}
                    className="w-full px-2.5 py-1.5 bg-canvas border border-border rounded-xs text-small text-ink font-mono"
                  />
                </div>
                <div>
                  <label className="block text-xs text-ink-muted mb-1">Max Hum (%)</label>
                  <input
                    type="number"
                    step="1"
                    value={thresholdForm.maxHumidity}
                    onChange={(e) => setThresholdForm((f) => ({ ...f, maxHumidity: e.target.value }))}
                    className="w-full px-2.5 py-1.5 bg-canvas border border-border rounded-xs text-small text-ink font-mono"
                  />
                </div>
              </div>

              <div className="flex justify-end">
                <Button type="submit" variant="secondary" size="sm" disabled={simBusy || !selectedBatchId}>
                  <Sliders size={13} className="mr-1.5" /> Save Safe Thresholds
                </Button>
              </div>
            </form>
          </CardBody>
        </Card>
      </div>

      {/* Dual Charts: Temperature & Humidity History */}
      <div className="grid lg:grid-cols-2 gap-6">
        <Card>
          <CardHeader
            title="Simulated Temperature History (°C)"
            description={`Configured envelope: ${minT}°C – ${maxT}°C`}
          />
          <CardBody>
            {readings.length === 0 ? (
              <div className="py-12 text-center text-ink-muted">
                <Thermometer size={32} className="mx-auto mb-2 opacity-30" />
                <p className="text-small">Click &ldquo;Start Simulation&rdquo; above to begin generating simulated readings.</p>
              </div>
            ) : (
              <div className="h-64 w-full">
                <ResponsiveContainer width="100%" height="100%">
                  <LineChart data={chartData} margin={{ top: 10, right: 20, left: 0, bottom: 0 }}>
                    <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                    <XAxis dataKey="time" stroke="#64748b" fontSize={11} />
                    <YAxis domain={["auto", "auto"]} stroke="#64748b" fontSize={11} unit="°C" />
                    <Tooltip />
                    <ReferenceLine y={maxT} stroke="#ef4444" strokeDasharray="4 4" label={{ value: `Max ${maxT}°C`, fill: "#ef4444", fontSize: 10 }} />
                    <ReferenceLine y={minT} stroke="#3b82f6" strokeDasharray="4 4" label={{ value: `Min ${minT}°C`, fill: "#3b82f6", fontSize: 10 }} />
                    <Line type="monotone" dataKey="temperature" stroke="#0284c7" strokeWidth={2.5} dot={{ r: 2.5 }} isAnimationActive={false} />
                  </LineChart>
                </ResponsiveContainer>
              </div>
            )}
          </CardBody>
        </Card>

        <Card>
          <CardHeader
            title="Simulated Humidity History (%)"
            description={`Configured envelope: ${minH}% – ${maxH}% RH`}
          />
          <CardBody>
            {readings.length === 0 ? (
              <div className="py-12 text-center text-ink-muted">
                <Droplets size={32} className="mx-auto mb-2 opacity-30" />
                <p className="text-small">Humidity telemetry renders alongside temperature once simulated readings arrive.</p>
              </div>
            ) : (
              <div className="h-64 w-full">
                <ResponsiveContainer width="100%" height="100%">
                  <LineChart data={chartData} margin={{ top: 10, right: 20, left: 0, bottom: 0 }}>
                    <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                    <XAxis dataKey="time" stroke="#64748b" fontSize={11} />
                    <YAxis domain={[0, 100]} stroke="#64748b" fontSize={11} unit="%" />
                    <Tooltip />
                    <ReferenceLine y={maxH} stroke="#f59e0b" strokeDasharray="4 4" label={{ value: `Max ${maxH}%`, fill: "#d97706", fontSize: 10 }} />
                    <ReferenceLine y={minH} stroke="#6366f1" strokeDasharray="4 4" label={{ value: `Min ${minH}%`, fill: "#4f46e5", fontSize: 10 }} />
                    <Line type="monotone" dataKey="humidity" stroke="#0d9488" strokeWidth={2.5} dot={{ r: 2.5 }} isAnimationActive={false} />
                  </LineChart>
                </ResponsiveContainer>
              </div>
            )}
          </CardBody>
        </Card>
      </div>

      {/* Breach History */}
      {alerts.length > 0 && (
        <Card>
          <CardHeader title={`Breach & Excursion History (${alerts.length})`} />
          <CardBody className="grid gap-3 md:grid-cols-2">
            {alerts.map((al) => (
              <div
                key={al.id}
                className={`p-4 rounded-xs border flex flex-col justify-between ${
                  al.status === "RESOLVED"
                    ? "bg-canvas border-border opacity-75"
                    : "bg-danger-tint/30 border-danger/30"
                }`}
              >
                <div>
                  <div className="flex items-center justify-between gap-2 mb-1">
                    <div className="flex items-center gap-1.5">
                      <span className="px-2 py-0.5 rounded-full text-[11px] font-bold bg-danger text-white">
                        {al.severity}
                      </span>
                      <span className="px-2 py-0.5 rounded-xs text-[11px] font-mono bg-canvas border border-border text-ink">
                        {al.alertCategory}
                      </span>
                      {al.occurrenceCount > 1 && (
                        <span className="text-xs font-mono text-ink-muted">×{al.occurrenceCount}</span>
                      )}
                    </div>
                    <span className="text-xs text-ink-muted">{new Date(al.createdAt).toLocaleTimeString()}</span>
                  </div>
                  <p className="text-small font-medium text-ink mt-1.5">{al.message}</p>
                  <div className="grid grid-cols-2 gap-1.5 mt-2 text-xs text-ink-muted">
                    <div>Temp: <strong className="text-ink">{al.recordedTemperature.toFixed(1)}°C</strong></div>
                    <div>Humidity: <strong className="text-ink">{al.recordedHumidity != null ? `${al.recordedHumidity.toFixed(1)}%` : "—"}</strong></div>
                    <div>Duration: {al.durationMinutes} min</div>
                    <div>Status: <strong>{al.status}</strong></div>
                  </div>
                </div>
                {al.status !== "RESOLVED" && (
                  <div className="flex gap-2 mt-3 pt-2 border-t border-border/50">
                    {al.status === "ACTIVE" && (
                      <Button size="sm" variant="secondary" onClick={() => handleAlertStatus(al.id, "ACKNOWLEDGED")}>
                        Acknowledge
                      </Button>
                    )}
                    <Button size="sm" variant="ghost" onClick={() => handleAlertStatus(al.id, "RESOLVED")}>
                      <Check size={12} className="mr-1" /> Resolve
                    </Button>
                  </div>
                )}
              </div>
            ))}
          </CardBody>
        </Card>
      )}

      {/* Manual Simulated Point Form */}
      <Card>
        <CardHeader
          title="Inject Custom Simulated Reading"
          description="Send a one-off simulated point for edge-case threshold testing."
        />
        <CardBody>
          <form onSubmit={handleManualReadingSubmit} className="space-y-4">
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                onClick={() => { setInputTemp("4.5"); setInputHum("48.0"); }}
                className="px-2.5 py-1 text-xs rounded-full bg-emerald-50 text-emerald-700 border border-emerald-200 inline-flex items-center gap-1"
              >
                <CheckCircle2 size={12} /> Safe (4.5°C / 48%)
              </button>
              <button
                type="button"
                onClick={() => { setInputTemp("12.5"); setInputHum("55.0"); }}
                className="px-2.5 py-1 text-xs rounded-full bg-red-50 text-red-700 border border-red-200 inline-flex items-center gap-1"
              >
                <Flame size={12} /> Heat Spike (12.5°C)
              </button>
              <button
                type="button"
                onClick={() => { setInputTemp("-1.5"); setInputHum("45.0"); }}
                className="px-2.5 py-1 text-xs rounded-full bg-blue-50 text-blue-700 border border-blue-200 inline-flex items-center gap-1"
              >
                <Snowflake size={12} /> Freeze (-1.5°C)
              </button>
              <button
                type="button"
                onClick={() => { setInputTemp("4.8"); setInputHum("84.0"); }}
                className="px-2.5 py-1 text-xs rounded-full bg-sky-50 text-sky-700 border border-sky-200 inline-flex items-center gap-1"
              >
                <Droplets size={12} /> Humidity Breach (84%)
              </button>
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
              <input
                type="number"
                step="0.1"
                value={inputTemp}
                onChange={(e) => setInputTemp(e.target.value)}
                placeholder="Temp (°C)"
                className="px-3 py-2 bg-canvas border border-border rounded-xs text-small font-mono"
                required
              />
              <input
                type="number"
                step="0.1"
                value={inputHum}
                onChange={(e) => setInputHum(e.target.value)}
                placeholder="Humidity (%)"
                className="px-3 py-2 bg-canvas border border-border rounded-xs text-small font-mono"
              />
              <input
                type="text"
                value={inputDevice}
                onChange={(e) => setInputDevice(e.target.value)}
                placeholder="Simulated Sensor ID"
                className="px-3 py-2 bg-canvas border border-border rounded-xs text-small font-mono"
              />
              <input
                type="text"
                value={inputLocation}
                onChange={(e) => setInputLocation(e.target.value)}
                placeholder="Location"
                className="px-3 py-2 bg-canvas border border-border rounded-xs text-small"
              />
            </div>
            <div className="flex justify-end">
              <Button type="submit" disabled={submittingReading || !selectedBatchId}>
                <Send size={14} className="mr-1.5" />
                {submittingReading ? "Recording…" : "Send Simulated Point"}
              </Button>
            </div>
          </form>
        </CardBody>
      </Card>

      {/* Telemetry Ledger Table */}
      {readings.length > 0 && (
        <Card>
          <CardHeader
            title="Simulated Telemetry Ledger"
            description={`Showing latest ${Math.min(15, readings.length)} of ${readings.length} stored reading(s).`}
          />
          <div className="overflow-x-auto">
            <table className="w-full text-small text-left">
              <thead className="bg-canvas border-b border-border text-xs text-ink-muted uppercase">
                <tr>
                  <th className="py-2.5 px-4">Timestamp</th>
                  <th className="py-2.5 px-4">Sensor ID</th>
                  <th className="py-2.5 px-4">Temp</th>
                  <th className="py-2.5 px-4">Humidity</th>
                  <th className="py-2.5 px-4">Location</th>
                  <th className="py-2.5 px-4">Status</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {readings.slice(-15).reverse().map((r) => (
                  <tr key={r.id}>
                    <td className="py-2 px-4 font-mono text-xs text-ink">
                      <span className="inline-flex items-center gap-1"><Clock size={11} /> {new Date(r.recordedAt).toLocaleString()}</span>
                    </td>
                    <td className="py-2 px-4 font-mono text-xs text-ink">
                      {r.deviceId} {r.simulated && <span className="text-[10px] text-sky-700 font-bold">(SIM)</span>}
                    </td>
                    <td className="py-2 px-4 font-semibold text-ink">{r.temperature.toFixed(1)}°C</td>
                    <td className="py-2 px-4 text-ink">{r.humidity != null ? `${r.humidity.toFixed(1)}%` : "—"}</td>
                    <td className="py-2 px-4 text-xs text-ink-muted"><span className="inline-flex items-center gap-1"><MapPin size={11} /> {r.location || "Storage"}</span></td>
                    <td className="py-2 px-4">
                      <span className={`text-xs px-2 py-0.5 rounded-full font-bold ${
                        r.sensorStatus === "CRITICAL" ? "bg-danger text-white"
                          : r.sensorStatus === "WARNING" ? "bg-amber-100 text-amber-800"
                          : "bg-emerald-50 text-emerald-700"
                      }`}>
                        {r.sensorStatus || "SAFE"}
                      </span>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Card>
      )}
    </div>
  );
}
