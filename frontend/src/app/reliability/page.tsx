"use client";

import { useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { apiFetch } from "@/lib/api";

interface ReliabilityMetrics {
  outbox_pending: number;
  outbox_failed: number;
  unknown_attempts: number;
  webhook_dead_letters: number;
  timestamp: string;
}

export default function ReliabilityPage() {
  const [health, setHealth] = useState<{ status: string; timestamp: string } | null>(null);
  const [metrics, setMetrics] = useState<ReliabilityMetrics | null>(null);

  useEffect(() => {
    apiFetch<{ status: string; timestamp: string }>("/reliability/health").then(setHealth).catch(() => {});
    apiFetch<ReliabilityMetrics>("/reliability/metrics").then(setMetrics).catch(() => {});
  }, []);

  return (
    <AppShell>
      <div className="space-y-6">
        <div>
          <h1 className="text-2xl font-semibold text-white">Reliability &amp; Workers</h1>
          <p className="text-sm text-slate-400">Outbox backlog, UNKNOWN reconciliation, and dead-letter queues</p>
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-4">
          <div className="p-4 rounded-xl bg-[#111827] border border-slate-800 space-y-1">
            <div className="text-xs text-slate-400">API Health</div>
            <div className="text-xl font-mono text-emerald-400">{health?.status ?? "—"}</div>
          </div>
          <div className="p-4 rounded-xl bg-[#111827] border border-slate-800 space-y-1">
            <div className="text-xs text-slate-400">Outbox Pending</div>
            <div className="text-xl font-mono text-white">{metrics?.outbox_pending ?? "—"}</div>
          </div>
          <div className="p-4 rounded-xl bg-[#111827] border border-slate-800 space-y-1">
            <div className="text-xs text-slate-400">Outbox Failed</div>
            <div className="text-xl font-mono text-rose-400">{metrics?.outbox_failed ?? "—"}</div>
          </div>
          <div className="p-4 rounded-xl bg-[#111827] border border-slate-800 space-y-1">
            <div className="text-xs text-slate-400">UNKNOWN Attempts</div>
            <div className="text-xl font-mono text-amber-400">{metrics?.unknown_attempts ?? "—"}</div>
          </div>
          <div className="p-4 rounded-xl bg-[#111827] border border-slate-800 space-y-1">
            <div className="text-xs text-slate-400">Webhook Dead Letters</div>
            <div className="text-xl font-mono text-rose-400">{metrics?.webhook_dead_letters ?? "—"}</div>
          </div>
        </div>
      </div>
    </AppShell>
  );
}
