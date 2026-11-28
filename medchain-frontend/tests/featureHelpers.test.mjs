import test from "node:test";
import assert from "node:assert/strict";
import {
  STORAGE_CATEGORY_PRESETS,
  classifyColdChainReading,
  validateBatchDates,
  computeRecallCompletionPct,
} from "../src/utils/featureHelpers.js";

test("classifyColdChainReading detects SAFE, WARNING, and CRITICAL states across temp and humidity", () => {
  const range = { minTemp: 2, maxTemp: 8, minHumidity: 30, maxHumidity: 65 };
  assert.equal(classifyColdChainReading(5.0, 48.0, range), "SAFE");
  assert.equal(classifyColdChainReading(5.0, 82.0, range), "WARNING");
  assert.equal(classifyColdChainReading(10.5, 50.0, range), "WARNING");
  assert.equal(classifyColdChainReading(15.0, 50.0, range), "CRITICAL");
});

test("classifyColdChainReading respects ultra-cold storage preset", () => {
  const ultra = STORAGE_CATEGORY_PRESETS.ULTRA_COLD_VACCINE;
  assert.equal(classifyColdChainReading(-70.0, 35.0, ultra), "SAFE");
  assert.equal(classifyColdChainReading(-40.0, 35.0, ultra), "CRITICAL");
});

test("validateBatchDates requires expiry strictly after manufacturing date", () => {
  assert.equal(validateBatchDates("2026-01-01", "2027-01-01"), true);
  assert.equal(validateBatchDates("2026-01-01", "2026-01-01"), false);
  assert.equal(validateBatchDates("2026-05-01", "2026-01-01"), false);
});

test("computeRecallCompletionPct calculates bounded percentage", () => {
  assert.equal(computeRecallCompletionPct(150, 50, 500), 40);
  assert.equal(computeRecallCompletionPct(600, 0, 500), 100);
  assert.equal(computeRecallCompletionPct(0, 0, 0), 0);
});
