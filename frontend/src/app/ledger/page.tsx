"use client";

import { useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { apiFetch, formatInr } from "@/lib/api";

interface LedgerAccount {
  id: string;
  code: string;
  normalSide: string;
  currency: string;
  balanceMinor: number;
}

interface Journal {
  id: string;
  journalType: string;
  sourceType: string;
  sourceId: string;
  postedAt: string;
  entries: Array<{
    id: string;
    accountId: string;
    debitMinor: number;
    creditMinor: number;
  }>;
}

export default function LedgerPage() {
  const [accounts, setAccounts] = useState<LedgerAccount[]>([]);
  const [journals, setJournals] = useState<Journal[]>([]);
  const [reconMsg, setReconMsg] = useState("");

  useEffect(() => {
    apiFetch<LedgerAccount[]>("/ledger/accounts").then(setAccounts).catch(() => {});
    apiFetch<{ items: Journal[] }>("/ledger/journals?size=30")
      .then((r) => setJournals(r.items ?? []))
      .catch(() => {});
  }, []);

  async function runRecon() {
    try {
      const res = await apiFetch<{ mismatches: unknown[]; checkedAt: string }>("/ledger/reconciliation");
      setReconMsg(
        res.mismatches.length === 0
          ? `Verified 0 mismatches at ${new Date(res.checkedAt).toLocaleTimeString()}`
          : `ALERT: ${res.mismatches.length} mismatch(es) detected`
      );
    } catch (e) {
      setReconMsg(e instanceof Error ? e.message : "Reconciliation requires ADMIN or SUPPORT role");
    }
  }

  return (
    <AppShell>
      <div className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h1 className="text-2xl font-semibold text-white">Double-Entry Ledger</h1>
            <p className="text-sm text-slate-400">Immutable journals, signed account balances, and reconciliation</p>
          </div>
          <button
            onClick={runRecon}
            className="px-4 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 border border-slate-700 text-sm text-slate-100"
          >
            Run Balance Reconciliation
          </button>
        </div>

        {reconMsg && (
          <div className="p-3 rounded-lg bg-sky-500/10 border border-sky-500/30 text-sky-300 text-sm">
            {reconMsg}
          </div>
        )}

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
          {accounts.map((a) => (
            <div key={a.id} className="p-4 rounded-xl bg-[#111827] border border-slate-800 space-y-1">
              <div className="flex items-center justify-between">
                <span className="text-xs font-mono text-sky-400">{a.code}</span>
                <span className="text-[11px] font-mono text-slate-500">{a.normalSide}</span>
              </div>
              <div
                className={`text-xl font-mono tabular-nums font-semibold ${
                  a.balanceMinor < 0 ? "text-rose-400" : "text-emerald-400"
                }`}
              >
                {formatInr(a.balanceMinor)}
              </div>
              <div className="text-[11px] font-mono text-slate-500 truncate">{a.id}</div>
            </div>
          ))}
        </div>

        <div className="rounded-xl bg-[#111827] border border-slate-800 overflow-hidden">
          <div className="px-5 py-4 border-b border-slate-800 font-medium text-slate-100">
            Recent Immutable Journals
          </div>
          <div className="divide-y divide-slate-800/70">
            {journals.map((j) => (
              <div key={j.id} className="p-4 space-y-2 text-xs">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="font-mono text-emerald-400 font-semibold">{j.journalType}</span>
                  <span className="font-mono text-slate-400">
                    {j.sourceType}:{j.sourceId.slice(0, 13)}...
                  </span>
                </div>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2 pl-2 border-l-2 border-slate-700">
                  {j.entries.map((e) => (
                    <div key={e.id} className="flex items-center justify-between font-mono text-slate-300">
                      <span>{e.accountId.slice(0, 10)}...</span>
                      <span>
                        {e.debitMinor > 0 ? `Dr ${formatInr(e.debitMinor)}` : `Cr ${formatInr(e.creditMinor)}`}
                      </span>
                    </div>
                  ))}
                </div>
              </div>
            ))}
            {journals.length === 0 && (
              <div className="p-6 text-center text-sm text-slate-400">No ledger journals posted yet.</div>
            )}
          </div>
        </div>
      </div>
    </AppShell>
  );
}
