"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { apiFetch, formatInr } from "@/lib/api";

interface Payment {
  id: string;
  amountMinor: number;
  currency: string;
  status: string;
  captureMethod: string;
  settledAt: string | null;
  createdAt: string;
}

export default function PaymentsPage() {
  const [payments, setPayments] = useState<Payment[]>([]);
  const [statusFilter, setStatusFilter] = useState("");
  const [search, setSearch] = useState("");
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    setLoading(true);
    const qs = statusFilter ? `?status=${encodeURIComponent(statusFilter)}&size=50` : "?size=50";
    apiFetch<{ items: Payment[] }>(`/payments${qs}`)
      .then((res) => setPayments(res.items ?? []))
      .finally(() => setLoading(false));
  }, [statusFilter]);

  const filtered = payments.filter((p) =>
    search ? p.id.toLowerCase().includes(search.toLowerCase()) : true
  );

  return (
    <AppShell>
      <div className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h1 className="text-2xl font-semibold text-white">Payments</h1>
            <p className="text-sm text-slate-400">Authorize, capture, cancel, and inspect state history</p>
          </div>
          <div className="flex flex-wrap gap-2">
            <input
              type="text"
              placeholder="Search ID prefix..."
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              className="px-3 py-1.5 rounded-lg bg-[#111827] border border-slate-700 text-sm text-white"
            />
            <select
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value)}
              className="px-3 py-1.5 rounded-lg bg-[#111827] border border-slate-700 text-sm text-white"
            >
              <option value="">All statuses</option>
              {["CREATED", "PENDING", "AUTHORIZED", "CAPTURED", "SETTLED", "DECLINED", "FAILED", "CANCELLED", "REFUND_PENDING", "PARTIALLY_REFUNDED", "REFUNDED"].map((s) => (
                <option key={s} value={s}>{s}</option>
              ))}
            </select>
          </div>
        </div>

        <div className="rounded-xl bg-[#111827] border border-slate-800 overflow-hidden">
          {loading ? (
            <div className="p-6 text-sm text-slate-400">Loading payments...</div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-sm text-left">
                <thead className="text-xs text-slate-400 border-b border-slate-800 bg-[#0d1320]">
                  <tr>
                    <th className="px-5 py-3">Payment ID</th>
                    <th className="px-5 py-3">Amount</th>
                    <th className="px-5 py-3">Status</th>
                    <th className="px-5 py-3">Capture</th>
                    <th className="px-5 py-3">Settled At</th>
                    <th className="px-5 py-3">Created</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800/70">
                  {filtered.map((p) => (
                    <tr key={p.id} className="hover:bg-slate-800/30">
                      <td className="px-5 py-3 font-mono text-xs">
                        <Link href={`/payments/${p.id}`} className="text-sky-400 hover:underline">
                          {p.id}
                        </Link>
                      </td>
                      <td className="px-5 py-3 font-mono tabular-nums">{formatInr(p.amountMinor)}</td>
                      <td className="px-5 py-3">
                        <span className="px-2 py-0.5 rounded text-xs font-mono bg-slate-800 text-slate-200">
                          {p.status}
                        </span>
                      </td>
                      <td className="px-5 py-3 text-slate-400">{p.captureMethod}</td>
                      <td className="px-5 py-3 text-xs text-slate-400">
                        {p.settledAt ? new Date(p.settledAt).toLocaleString() : "—"}
                      </td>
                      <td className="px-5 py-3 text-xs text-slate-400">
                        {new Date(p.createdAt).toLocaleString()}
                      </td>
                    </tr>
                  ))}
                  {filtered.length === 0 && (
                    <tr>
                      <td colSpan={6} className="px-5 py-8 text-center text-slate-400">
                        No matching payments found.
                      </td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>
          )}
        </div>
      </div>
    </AppShell>
  );
}
