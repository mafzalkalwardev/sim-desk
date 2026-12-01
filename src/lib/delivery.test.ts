import fs from "fs";
import os from "os";
import path from "path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { resetDb } from "../db/client";
import {
  createPairing,
  ingestInbox,
  listMessages,
  pending,
  queueMessages,
  registerDevice,
  report,
} from "./messages";

let dir = "";

beforeEach(() => {
  dir = fs.mkdtempSync(path.join(os.tmpdir(), "sim-desk-delivery-"));
  process.env.DATABASE_PATH = path.join(dir, "test.sqlite");
  process.env.SIMDESK_WAKE = "0";
  delete process.env.SIMDESK_LEASE_MS;
  resetDb();
});

afterEach(() => {
  resetDb();
  fs.rmSync(dir, { recursive: true, force: true });
});

function phone() {
  const pairing = createPairing();
  const registered = registerDevice(pairing.code, "Test");
  if (!registered.ok) throw new Error(registered.error);
  return registered.data;
}

describe("delivery semantics", () => {
  it("does not offer a leased text again while its sent report is pending", () => {
    const device = phone();
    const queued = queueMessages({ to: ["+923001234567"], body: "hello" });
    expect(queued.ok).toBe(true);
    const first = pending(device.id, device.token);
    const second = pending(device.id, device.token);
    expect(first.ok && first.data.length).toBe(1);
    expect(second.ok && second.data.length).toBe(0);
  });

  it("offers a text again after its lease ends", async () => {
    process.env.SIMDESK_LEASE_MS = "20";
    const device = phone();
    queueMessages({ to: ["+923001234567"], body: "hello" });
    pending(device.id, device.token);
    await new Promise((resolve) => setTimeout(resolve, 40));
    const again = pending(device.id, device.token);
    expect(again.ok && again.data.length).toBe(1);
  });

  it("stops offering a text once the phone reports it sent", () => {
    process.env.SIMDESK_LEASE_MS = "1";
    const device = phone();
    const queued = queueMessages({ to: ["+923001234567"], body: "hello" });
    if (!queued.ok) throw new Error(queued.error);
    pending(device.id, device.token);
    report(device.id, device.token, queued.data[0].id, "sent", null);
    const again = pending(device.id, device.token);
    expect(again.ok && again.data.length).toBe(0);
  });

  it("matches two identical sends to two provider rows without a duplicate", () => {
    const device = phone();
    queueMessages({ to: ["+923001234567"], body: "same" });
    queueMessages({ to: ["+923001234567"], body: "same" });
    ingestInbox(device.id, device.token, [
      { providerId: "1", address: "03001234567", body: "same", direction: "out" },
      { providerId: "2", address: "03001234567", body: "same", direction: "out" },
    ]);
    const out = listMessages().filter((row) => row.direction === "out");
    expect(out.length).toBe(2);
  });

  it("matches a sent copy that arrives after the phone was offline for 11 minutes", () => {
    const device = phone();
    queueMessages({ to: ["+923001234567"], body: "late copy" });
    const later = Date.now() + 11 * 60 * 1000;
    const clock = vi.spyOn(Date, "now").mockReturnValue(later);
    ingestInbox(device.id, device.token, [
      { providerId: "5", address: "03001234567", body: "late copy", direction: "out" },
    ]);
    clock.mockRestore();
    const out = listMessages().filter((row) => row.direction === "out");
    expect(out.length).toBe(1);
  });

  it("ingests the same inbox batch twice without duplicate rows", () => {
    const device = phone();
    const batch = [{ providerId: "9", address: "+923001234567", body: "hi", direction: "in" as const }];
    ingestInbox(device.id, device.token, batch);
    ingestInbox(device.id, device.token, batch);
    expect(listMessages().length).toBe(1);
  });
});
