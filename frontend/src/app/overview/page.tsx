"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { apiFetch, formatInr, newIdempotencyKey } from "@/lib/api";
import { Sparkles } from "lucide-react";

interface Payment {
  id: string;
  amountMinor: number;
  capturedAmountMinor: number | null;
  currency: string;
  status: string;
  captureMethod: string;
  createdAt: string;
}

interface Refund {
  id: string;
  amountMinor: number;
  status: string;
}

export default function OverviewPage() {
  const [payments, setPayments] = useState<Payment[]>([]);
  const [refunds, setRefunds] = useState<Refund[]>([]);
  const [loading, setLoading] = useState(true);
  const [generating, setGenerating] = useState(false);
  const [error, setError] = useState("");

  async function loadData() {
    setLoading(true);
    try {
      const [pRes, rRes] = await Promise.all([
        apiFetch<{ items: Payment[] }>("/payments?size=50"),
        apiFetch<{ items: Refund[] }>("/refunds?size=50"),
      ]);
      setPayments(pRes.items ?? []);
      setRefunds(rRes.items ?? []);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load overview");
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    loadData();
  }, []);

  async function generateTestTransactions() {
    setGenerating(true);
    setError("");
    try {
      const customer = await apiFetch<{ id: string }>("/customers", {
        method: "POST",
        body: JSON.stringify({
          email: `demo.${Date.now()}@customer.in`,
          name: "Demo Customer",
        }),
      });
      const amounts = [12500, 49900, 8500];
      for (let i = 0; i < amounts.length; i++) {
        const order = await apiFetch<{ id: string }>("/orders", {
          method: "POST",
          body: JSON.stringify({
            customer_id: customer.id,
            amount_minor: amounts[i],
            currency: "INR",
            merchant_order_ref: `ORD-${Date.now()}-${i}`,
          }),
        });
        await apiFetch("/payments", {
          method: "POST",
          idempotencyKey: newIdempotencyKey(),
          body: JSON.stringify({
            order_id: order.id,
            customer_id: customer.id,
            amount_minor: amounts[i],
            currency: "INR",
            capture_method: "automatic",
          }),
        });
      }
      await loadData();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to generate transactions");
    } finally {
      setGenerating(false);
    }
  }

  const successful = payments.filter((p) =>
    ["CAPTURED", "SETTLED", "PARTIALLY_REFUNDED", "REFUNDED"].includes(p.status)
  );
  const failed = payments.filter((p) => ["DECLINED", "FAILED"].includes(p.status));
  const totalVolume = successful.reduce((acc, p) => acc + (p.capturedAmountMinor ?? p.amountMinor), 0);
  const refundVolume = refunds
    .filter((r) => r.status === "COMPLETED")
    .reduce((acc, r) => acc + r.amountMinor, 0);
  const successRate =
    payments.length > 0 ? Math.round((successful.length / payments.length) * 100) : 0;

  return (
    <AppShell>
      <div className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h1 className="text-2xl font-semibold text-white">Overview</h1>
            <p className="text-sm text-slate-400">Real-time payment volume and settlement health</p>
          </div>
          <button
            onClick={generateTestTransactions}
            disabled={generating}
            className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-emerald-500 hover:bg-emerald-400 disabled:opacity-50 text-slate-950 font-semibold text-sm transition-colors"
          >
            <Sparkles className="w-4 h-4" />
            <span>{generating ? "Generating..." : "Generate test transactions"}</span>
          </button>
        </div>

        {error && (
          <div className="p-3 rounded-lg bg-rose-500/10 border border-rose-500/30 text-rose-400 text-sm">
            {error}
          </div>
        )}

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-4">
          {[
            { label: "Captured Volume", value: formatInr(totalVolume), tone: "text-emerald-400" },
            { label: "Successful", value: String(successful.length), tone: "text-white" },
            { label: "Failed / Declined", value: String(failed.length), tone: "text-rose-400" },
            { label: "Completed Refunds", value: formatInr(refundVolume), tone: "text-amber-400" },
            { label: "Success Rate", value: `${successRate}%`, tone: "text-sky-400" },
          ].map((k) => (
            <div key={k.label} className="p-4 rounded-xl bg-[#111827] border border-slate-800 space-y-1">
              <div className="text-xs text-slate-400">{k.label}</div>
              <div className={`text-xl font-semibold font-mono tabular-nums ${k.tone}`}>
                {k.value}
              </div>
            </div>
          ))}
        </div>

        <div className="rounded-xl bg-[#111827] border border-slate-800 overflow-hidden">
          <div className="px-5 py-4 border-b border-slate-800 flex items-center justify-between">
            <h2 className="font-medium text-slate-100">Recent Transactions</h2>
            <Link href="/payments" className="text-xs text-emerald-400 hover:underline">
              View all
            </Link>
          </div>
          {loading ? (
            <div className="p-6 text-sm text-slate-400">Loading...</div>
          ) : payments.length === 0 ? (
            <div className="p-8 text-center space-y-3">
              <p className="text-sm text-slate-400">No payments yet.</p>
              <button
                onClick={generateTestTransactions}
                disabled={generating}
                className="px-4 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-100 text-xs font-medium border border-slate-700"
              >
                Generate test transactions
              </button>
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-sm text-left">
                <thead className="text-xs text-slate-400 border-b border-slate-800 bg-[#0d1320]">
                  <tr>
                    <th className="px-5 py-3">Payment ID</th>
                    <th className="px-5 py-3">Amount</th>
                    <th className="px-5 py-3">Status</th>
                    <th className="px-5 py-3">Method</th>
                    <th className="px-5 py-3">Created</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-800/70">
                  {payments.slice(0, 10).map((p) => (
                    <tr key={p.id} className="hover:bg-slate-800/30">
                      <td className="px-5 py-3 font-mono text-xs">
                        <Link href={`/payments/${p.id}`} className="text-sky-400 hover:underline">
                          {p.id.slice(0, 13)}...
                        </Link>
                      </td>
                      <td className="px-5 py-3 font-mono tabular-nums text-slate-100">
                        {formatInr(p.amountMinor)}
                      </td>
                      <td className="px-5 py-3">
                        <span className="px-2 py-0.5 rounded text-xs font-mono bg-slate-800 text-slate-200">
                          {p.status}
                        </span>
                      </td>
                      <td className="px-5 py-3 text-slate-400">{p.captureMethod}</td>
                      <td className="px-5 py-3 text-xs text-slate-400">
                        {new Date(p.createdAt).toLocaleString()}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      </div>
    </AppShell>
  );
}
