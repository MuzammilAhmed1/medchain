import { useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import QRCode from "react-qr-code";
import { PageHeader, Card, CardHeader, Input, Button, Alert } from "../../components/ui";
import { useAuth } from "../../context/AuthContext";
import { batchApi } from "../../services/batchApi";
import { downloadQrFromContainer } from "../../utils/qrDownload";
import { STORAGE_CATEGORY_PRESETS } from "../../utils/featureHelpers";

export default function CreateBatch() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const qrContainerRef = useRef(null);
  const [form, setForm] = useState({
    medicineName: "",
    manufacturingDate: "",
    expiryDate: "",
    quantity: "",
    medicineCategory: "COLD_CHAIN_STANDARD",
    minPermittedTemp: "2",
    maxPermittedTemp: "8",
    minPermittedHumidity: "30",
    maxPermittedHumidity: "65",
  });
  const [fieldErrors, setFieldErrors] = useState({});
  const [formError, setFormError] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [created, setCreated] = useState(null);

  const update = (field) => (e) => setForm((f) => ({ ...f, [field]: e.target.value }));

  const handleCategoryChange = (e) => {
    const key = e.target.value;
    const preset = STORAGE_CATEGORY_PRESETS[key];
    setForm((f) => ({
      ...f,
      medicineCategory: key,
      minPermittedTemp: preset ? String(preset.minTemp) : f.minPermittedTemp,
      maxPermittedTemp: preset ? String(preset.maxTemp) : f.maxPermittedTemp,
      minPermittedHumidity: preset ? String(preset.minHumidity) : f.minPermittedHumidity,
      maxPermittedHumidity: preset ? String(preset.maxHumidity) : f.maxPermittedHumidity,
    }));
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setFieldErrors({});
    setFormError("");

    const errors = {};
    if (!form.medicineName.trim()) errors.medicineName = "Medicine name is required.";
    if (!form.manufacturingDate) errors.manufacturingDate = "Manufacturing date is required.";
    if (!form.expiryDate) errors.expiryDate = "Expiry date is required.";
    if (form.manufacturingDate && form.expiryDate && form.expiryDate <= form.manufacturingDate) {
      errors.expiryDate = "Expiry date must be after manufacturing date.";
    }
    const qty = Number(form.quantity);
    if (!Number.isInteger(qty) || qty < 1) {
      errors.quantity = "Quantity must be a positive whole number.";
    }

    const minT = Number(form.minPermittedTemp);
    const maxT = Number(form.maxPermittedTemp);
    const minH = Number(form.minPermittedHumidity);
    const maxH = Number(form.maxPermittedHumidity);
    if (!Number.isFinite(minT) || !Number.isFinite(maxT) || minT >= maxT) {
      errors.maxPermittedTemp = "Max temperature must exceed min temperature.";
    }
    if (!Number.isFinite(minH) || !Number.isFinite(maxH) || minH < 0 || maxH > 100 || minH >= maxH) {
      errors.maxPermittedHumidity = "Humidity bounds must be between 0% and 100%, with max > min.";
    }

    if (Object.keys(errors).length > 0) {
      setFieldErrors(errors);
      setFormError("Please fix the highlighted fields.");
      return;
    }

    setSubmitting(true);

    try {
      const batch = await batchApi.create({
        medicineName: form.medicineName.trim(),
        manufacturingDate: form.manufacturingDate,
        expiryDate: form.expiryDate,
        quantity: Number(form.quantity),
        medicineCategory: form.medicineCategory,
        minPermittedTemp: minT,
        maxPermittedTemp: maxT,
        minPermittedHumidity: minH,
        maxPermittedHumidity: maxH,
      });
      setCreated(batch);
    } catch (err) {
      // The backend returns field-level messages like "quantity: must be at least 1"
      // in err.details - split those out so they land under the right input.
      if (err.details?.length) {
        const next = {};
        for (const detail of err.details) {
          const [field, ...rest] = detail.split(":");
          next[field.trim()] = rest.join(":").trim();
        }
        setFieldErrors(next);
        setFormError(err.details.join(" • "));
      } else {
        setFormError(err.message || "Could not create the batch.");
      }
    } finally {
      setSubmitting(false);
    }
  };

  if (created) {
    return (
      <div className="max-w-2xl">
        <PageHeader title="Batch created" description="The batch is recorded and ready to transfer." />
        <Card className="mb-6">
          <Alert tone="success" title={`${created.id} created successfully`}>
            {created.blockchainEvents?.length > 0
              ? "A BATCH_CREATED event was written to the chain."
              : "Saved to MedChain. No blockchain event was recorded — the chain service may be offline."}
          </Alert>
        </Card>
        <Card>
          <CardHeader title="QR code" subtitle="Print or attach this to the physical packaging" />
          <div className="flex flex-col items-center gap-4 py-2">
            <div ref={qrContainerRef} className="p-4 border border-border rounded-md bg-white">
              <QRCode value={created.id} size={160} />
            </div>
            <p className="font-mono text-small text-ink-muted">{created.id}</p>
            <div className="flex gap-3">
              <Button
                variant="secondary"
                onClick={() => downloadQrFromContainer(qrContainerRef.current, `${created.id}-qr.png`)}
              >
                Download QR
              </Button>
              <Button onClick={() => navigate(`/app/batches/${created.id}`)}>View batch details</Button>
            </div>
          </div>
        </Card>
      </div>
    );
  }

  return (
    <div className="max-w-2xl">
      <PageHeader
        title="Create medicine batch"
        description="Register a new batch and generate its QR code."
      />
      <Card>
        <form onSubmit={handleSubmit} className="flex flex-col gap-4">
          <Input
            label="Medicine name"
            placeholder="e.g. Amoxicillin 500mg"
            value={form.medicineName}
            onChange={update("medicineName")}
            error={fieldErrors.medicineName}
          />
          <Input label="Manufacturer" value={user?.organization || ""} disabled />
          <div className="grid sm:grid-cols-2 gap-4">
            <Input
              label="Manufacturing date"
              type="date"
              value={form.manufacturingDate}
              onChange={update("manufacturingDate")}
              error={fieldErrors.manufacturingDate}
            />
            <Input
              label="Expiry date"
              type="date"
              value={form.expiryDate}
              onChange={update("expiryDate")}
              error={fieldErrors.expiryDate}
            />
          </div>
          <Input
            label="Quantity"
            type="number"
            min="1"
            placeholder="e.g. 5000"
            value={form.quantity}
            onChange={update("quantity")}
            error={fieldErrors.quantity}
          />

          <div className="pt-2 border-t border-border space-y-3">
            <label className="block text-small font-medium text-ink">
              Storage Condition Category (Simulated Cold-Chain Thresholds)
              <select
                value={form.medicineCategory}
                onChange={handleCategoryChange}
                className="mt-1 w-full px-3 py-2 text-body bg-surface border border-border rounded-xs focus:outline-none focus:border-primary"
              >
                {Object.entries(STORAGE_CATEGORY_PRESETS).map(([key, preset]) => (
                  <option key={key} value={key}>{preset.label}</option>
                ))}
              </select>
            </label>
            <div className="grid grid-cols-2 gap-3">
              <Input
                label="Min temp (°C)"
                type="number"
                step="0.5"
                value={form.minPermittedTemp}
                onChange={update("minPermittedTemp")}
              />
              <Input
                label="Max temp (°C)"
                type="number"
                step="0.5"
                value={form.maxPermittedTemp}
                onChange={update("maxPermittedTemp")}
                error={fieldErrors.maxPermittedTemp}
              />
              <Input
                label="Min humidity (%)"
                type="number"
                step="1"
                value={form.minPermittedHumidity}
                onChange={update("minPermittedHumidity")}
              />
              <Input
                label="Max humidity (%)"
                type="number"
                step="1"
                value={form.maxPermittedHumidity}
                onChange={update("maxPermittedHumidity")}
                error={fieldErrors.maxPermittedHumidity}
              />
            </div>
          </div>

          {formError && <Alert tone="danger">{formError}</Alert>}
          <div className="flex gap-3 mt-2">
            <Button type="submit" disabled={submitting}>
              {submitting ? "Recording on chain…" : "Create batch"}
            </Button>
            <Button type="button" variant="ghost" onClick={() => navigate("/app/batches")}>
              Cancel
            </Button>
          </div>
        </form>
      </Card>
    </div>
  );
}
