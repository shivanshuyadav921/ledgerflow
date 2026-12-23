"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { apiFetch, formatInr } from "@/lib/api";

interface Refund {
  id: string;
  paymentId: string;
  amountMinor: number;
  currency: string;
  status: string;
  failureReason: string | null;
  createdAt: string;
}

export default function RefundsPage() {
  const [refunds, setRefunds] = useState<Refund[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    apiFetch<{ items: Refund[] }>("/refunds?size=50")
      .then((r) => setRefunds(r.items ?? []))
      .finally(() => setLoading(false));
  }, []);

  return (
    <AppShell>
      <div className="space-y-6">
        <div>
          <h1 className="text-2xl font-semibold text-white">Refunds</h1>
          <p className="text-sm text-slate-400">Partial and full refunds (platform fees are retained)</p>
        </div>

        <div className="rounded-xl bg-[#111827] border border-slate-800 overflow-hidden">
          {loading ? (
            <div className="p-6 text-sm text-slate-400">Loading refunds...</div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-sm text-left">
                <thead className="text-xs text-slate-400 border-b border-slate-800 bg-[#0d1320]">
                  <tr>
                    <th className="px-5 py-3">Refund ID</th>
                    <th className="px-5 py-3">Payment</th>
                    <th className="px-5 py-3">Amount</th>
                    <th className="px-5 py-3">Status</th>
                    <th className="px-5 py-3">Created</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800/70">
                  {refunds.map((r) => (
                    <tr key={r.id} className="hover:bg-slate-800/30">
                      <td className="px-5 py-3 font-mono text-xs text-slate-200">{r.id}</td>
                      <td className="px-5 py-3 font-mono text-xs">
                        <Link href={`/payments/${r.paymentId}`} className="text-sky-400 hover:underline">
                          {r.paymentId.slice(0, 13)}...
                        </Link>
                      </td>
                      <td className="px-5 py-3 font-mono tabular-nums text-amber-400">
                        {formatInr(r.amountMinor)}
                      </td>
                      <td className="px-5 py-3">
                        <span className="px-2 py-0.5 rounded text-xs font-mono bg-slate-800 text-slate-200">
                          {r.status}
                        </span>
                      </td>
                      <td className="px-5 py-3 text-xs text-slate-400">
                        {new Date(r.createdAt).toLocaleString()}
                      </td>
                    </tr>
                  ))}
                  {refunds.length === 0 && (
                    <tr>
                      <td colSpan={5} className="px-5 py-8 text-center text-slate-400">
                        No refunds recorded yet.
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
