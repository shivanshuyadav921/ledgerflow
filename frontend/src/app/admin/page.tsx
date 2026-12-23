"use client";

import { useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { apiFetch } from "@/lib/api";

interface Merchant {
  id: string;
  name: string;
  feeBps: number;
  status: string;
}

interface AuditLog {
  id: string;
  role: string;
  action: string;
  resourceType: string;
  createdAt: string;
}

export default function AdminPage() {
  const [merchants, setMerchants] = useState<Merchant[]>([]);
  const [auditLogs, setAuditLogs] = useState<AuditLog[]>([]);
  const [providerMode, setProviderMode] = useState("success");
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");

  useEffect(() => {
    apiFetch<{ items: Merchant[] }>("/admin/merchants")
      .then((r) => setMerchants(r.items ?? []))
      .catch((e) => setError(e.message));
    apiFetch<{ items: AuditLog[] }>("/admin/audit-logs?size=20")
      .then((r) => setAuditLogs(r.items ?? []))
      .catch(() => {});
    apiFetch<{ default_mode: string }>("/admin/provider-settings")
      .then((r) => setProviderMode(r.default_mode))
      .catch(() => {});
  }, []);

  async function saveProviderMode(mode: string) {
    setProviderMode(mode);
    setMessage("");
    try {
      await apiFetch("/admin/provider-settings", {
        method: "PUT",
        body: JSON.stringify({ default_mode: mode }),
      });
      setMessage(`Provider default mode set to ${mode}`);
    } catch (e) {
      setError(e instanceof Error ? e.message : "Failed to update provider mode");
    }
  }

  async function toggleFailure(scenario: string, enabled: boolean) {
    setMessage("");
    try {
      await apiFetch(`/admin/failures/${scenario}`, {
        method: "POST",
        body: JSON.stringify({ enabled }),
      });
      setMessage(`Failure scenario ${scenario} = ${enabled}`);
    } catch (e) {
      setError(e instanceof Error ? e.message : "Failed to toggle failure");
    }
  }

  async function runSettlement() {
    setMessage("");
    try {
      const res = await apiFetch<{ paymentCount: number; totalMinor: number }>("/admin/settlements/run", {
        method: "POST",
      });
      setMessage(`Settled ${res.paymentCount} payment(s), total ${res.totalMinor} paise`);
    } catch (e) {
      setError(e instanceof Error ? e.message : "Settlement run failed");
    }
  }

  return (
    <AppShell>
      <div className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h1 className="text-2xl font-semibold text-white">Platform Admin</h1>
            <p className="text-sm text-slate-400">Merchants, mock provider modes, failure injection, and audit logs</p>
          </div>
          <button
            onClick={runSettlement}
            className="px-4 py-2 rounded-lg bg-emerald-500 text-slate-950 font-semibold text-sm"
          >
            Run Batch Settlement
          </button>
        </div>

        {error && <div className="p-3 rounded-lg bg-rose-500/10 border border-rose-500/30 text-rose-400 text-sm">{error}</div>}
        {message && <div className="p-3 rounded-lg bg-emerald-500/10 border border-emerald-500/30 text-emerald-400 text-sm">{message}</div>}

        <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
          <div className="p-5 rounded-xl bg-[#111827] border border-slate-800 space-y-3">
            <h2 className="font-medium text-slate-100">Mock Provider &amp; Failure Injection</h2>
            <div className="flex items-center gap-3">
              <label className="text-xs text-slate-400">Default Mode:</label>
              <select
                value={providerMode}
                onChange={(e) => saveProviderMode(e.target.value)}
                className="px-3 py-1.5 rounded-lg bg-[#090d16] border border-slate-700 text-sm text-white"
              >
                {["success", "decline", "timeout_processed", "timeout_not_processed", "temp_error", "delayed", "unavailable"].map((m) => (
                  <option key={m} value={m}>{m}</option>
                ))}
              </select>
            </div>
            <div className="flex flex-wrap gap-2 pt-2">
              <button
                onClick={() => toggleFailure("provider_timeout", true)}
                className="px-3 py-1.5 rounded-lg bg-amber-500/20 border border-amber-500/40 text-amber-300 text-xs"
              >
                Inject Timeout
              </button>
              <button
                onClick={() => toggleFailure("provider_timeout", false)}
                className="px-3 py-1.5 rounded-lg bg-slate-800 text-slate-300 text-xs"
              >
                Clear Timeout
              </button>
              <button
                onClick={() => toggleFailure("provider_unavailable", true)}
                className="px-3 py-1.5 rounded-lg bg-rose-500/20 border border-rose-500/40 text-rose-300 text-xs"
              >
                Inject Unavailable
              </button>
              <button
                onClick={() => toggleFailure("provider_unavailable", false)}
                className="px-3 py-1.5 rounded-lg bg-slate-800 text-slate-300 text-xs"
              >
                Clear Unavailable
              </button>
            </div>
          </div>

          <div className="p-5 rounded-xl bg-[#111827] border border-slate-800 space-y-3">
            <h2 className="font-medium text-slate-100">Merchants ({merchants.length})</h2>
            <div className="divide-y divide-slate-800/70 text-xs">
              {merchants.map((m) => (
                <div key={m.id} className="py-2 flex items-center justify-between">
                  <span className="text-slate-200">{m.name}</span>
                  <span className="font-mono text-slate-400">{m.feeBps} bps · {m.status}</span>
                </div>
              ))}
            </div>
          </div>
        </div>

        <div className="p-5 rounded-xl bg-[#111827] border border-slate-800 space-y-3">
          <h2 className="font-medium text-slate-100">Audit Logs</h2>
          <div className="divide-y divide-slate-800/70 text-xs">
            {auditLogs.map((a) => (
              <div key={a.id} className="py-2 flex flex-wrap items-center justify-between gap-2">
                <span className="font-mono text-sky-400">{a.action}</span>
                <span className="text-slate-400">{a.role} · {a.resourceType}</span>
                <span className="text-slate-500">{new Date(a.createdAt).toLocaleString()}</span>
              </div>
            ))}
          </div>
        </div>
      </div>
    </AppShell>
  );
}
