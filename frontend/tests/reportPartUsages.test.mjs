import test from "node:test";
import assert from "node:assert/strict";
import { summarizeReportPartUsages } from "../src/features/workorder/utils/reportPartUsages.mjs";

const usage = (overrides = {}) => ({
  workOrderId: 3,
  partId: 10,
  sku: "PT-010",
  partName: "패킹",
  quantity: 4,
  returnedQuantity: 1,
  ...overrides,
});

test("aggregates net usage across registrants by part", () => {
  assert.deepEqual(
    summarizeReportPartUsages([
      usage({ usedById: 1 }),
      usage({ usedById: 2, quantity: 2, returnedQuantity: 0 }),
      usage({ partId: 11, sku: "PT-011", quantity: 2, returnedQuantity: 2 }),
    ], 3),
    [{ partId: "10", sku: "PT-010", partName: "패킹", currentQuantity: 5 }],
  );
});

test("empty or fully returned usage has no used parts", () => {
  assert.deepEqual(summarizeReportPartUsages([], 3), []);
  assert.deepEqual(summarizeReportPartUsages([usage({ returnedQuantity: 4 })], 3), []);
});

test("rejects mismatched work order and invalid quantities", () => {
  assert.throws(() => summarizeReportPartUsages([usage({ workOrderId: 4 })], 3));
  assert.throws(() => summarizeReportPartUsages([usage({ returnedQuantity: 5 })], 3));
  assert.throws(() => summarizeReportPartUsages([usage({ quantity: -1 })], 3));
  assert.throws(() => summarizeReportPartUsages([usage({ quantity: 1.5 })], 3));
});
