"use client";

import { useParams } from "next/navigation";
import { useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { apiFetch, formatInr, newIdempotencyKey } from "@/lib/api";

interface PaymentDetail {
  id: string;
  merchantId: string;
  customerId: string;
  orderId: string;
  amountMinor: number;
  authorizedAmountMinor: number | null;
  capturedAmountMinor: number | null;
  currency: string;
  status: string;
  captureMethod: string;
  settledAt: string | null;
  createdAt: string;
  attempts: Array<{
    id: string;
    kind: string;
    status: string;
    providerReference: string | null;
    errorCode: string | null;
    createdAt: string;
  }>;
  stateHistory: Array<{
    id: string;
    fromStatus: string | null;
    toStatus: string;
    reason: string | null;
    actorType: string;
    createdAt: string;
  }>;
}

export default function PaymentDetailPage() {
  const { id } = useParams<{ id: string }>();
  const [payment, setPayment] = useState<PaymentDetail | null>(null);
  const [refundAmount, setRefundAmount] = useState("1000");
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");

  async function load() {
    const data = await apiFetch<PaymentDetail>(`/payments/${id}`);
    setPayment(data);
  }

  useEffect(() => {
    load().catch((e) => setError(e.message));
  }, [id]);

  async function doCapture() {
    setError("");
    setMessage("");
    try {
      await apiFetch(`/payments/${id}/capture`, {
        method: "POST",
        idempotencyKey: newIdempotencyKey(),
      });
      setMessage("Payment captured.");
      await load();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Capture failed");
    }
  }

  async function doCancel() {
    setError("");
    setMessage("");
    try {
      await apiFetch(`/payments/${id}/cancel`, {
        method: "POST",
        idempotencyKey: newIdempotencyKey(),
        body: JSON.stringify({ reason: "merchant_cancelled" }),
      });
      setMessage("Payment cancelled.");
      await load();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Cancel failed");
    }
  }

  async function doRefund(e: React.FormEvent) {
    e.preventDefault();
    setError("");
    setMessage("");
    try {
      await apiFetch(`/payments/${id}/refunds`, {
        method: "POST",
        idempotencyKey: newIdempotencyKey(),
        body: JSON.stringify({ amount_minor: Number(refundAmount), currency: "INR" }),
      });
      setMessage("Refund processed.");
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Refund failed");
    }
  }

  return (
    <AppShell>
      <div className="space-y-6">
        <h1 className="text-xl font-semibold text-white font-mono">Payment {id}</h1>

        {error && <div className="p-3 rounded-lg bg-rose-500/10 border border-rose-500/30 text-rose-400 text-sm">{error}</div>}
        {message && <div className="p-3 rounded-lg bg-emerald-500/10 border border-emerald-500/30 text-emerald-400 text-sm">{message}</div>}

        {payment && (
          <>
            <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
              <div className="p-4 rounded-xl bg-[#111827] border border-slate-800 space-y-1">
                <div className="text-xs text-slate-400">Amount</div>
                <div className="text-2xl font-mono text-white">{formatInr(payment.amountMinor)}</div>
              </div>
              <div className="p-4 rounded-xl bg-[#111827] border border-slate-800 space-y-1">
                <div className="text-xs text-slate-400">Status</div>
                <div className="text-lg font-mono text-emerald-400">{payment.status}</div>
              </div>
              <div className="p-4 rounded-xl bg-[#111827] border border-slate-800 space-y-1">
                <div className="text-xs text-slate-400">Settled At</div>
                <div className="text-sm font-mono text-slate-200">
                  {payment.settledAt ? new Date(payment.settledAt).toLocaleString() : "Unsettled"}
                </div>
              </div>
            </div>

            <div className="flex flex-wrap items-center gap-3">
              {payment.status === "AUTHORIZED" && (
                <button onClick={doCapture} className="px-4 py-2 rounded-lg bg-emerald-500 text-slate-950 font-semibold text-sm">
                  Capture Full Amount
                </button>
              )}
              {(payment.status === "CREATED" || payment.status === "AUTHORIZED") && (
                <button onClick={doCancel} className="px-4 py-2 rounded-lg bg-rose-500/20 border border-rose-500/40 text-rose-300 text-sm">
                  Cancel Payment
                </button>
              )}
              {["CAPTURED", "SETTLED", "PARTIALLY_REFUNDED"].includes(payment.status) && (
                <form onSubmit={doRefund} className="flex items-center gap-2">
                  <input
                    type="number"
                    min={1}
                    value={refundAmount}
                    onChange={(e) => setRefundAmount(e.target.value)}
                    className="w-36 px-3 py-2 rounded-lg bg-[#111827] border border-slate-700 text-sm font-mono text-white"
                  />
                  <button type="submit" className="px-4 py-2 rounded-lg bg-amber-500 text-slate-950 font-semibold text-sm">
                    Refund (paise)
                  </button>
                </form>
              )}
            </div>

            <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
              <div className="p-5 rounded-xl bg-[#111827] border border-slate-800 space-y-3">
                <h2 className="font-medium text-slate-100">State History</h2>
                <div className="space-y-2 text-xs">
                  {payment.stateHistory.map((h) => (
                    <div key={h.id} className="flex items-center justify-between py-2 border-b border-slate-800/70">
                      <div>
                        <span className="font-mono text-slate-300">{h.fromStatus ?? "∅"} → {h.toStatus}</span>
                        <div className="text-slate-500">{h.reason} ({h.actorType})</div>
                      </div>
                      <span className="text-slate-500">{new Date(h.createdAt).toLocaleTimeString()}</span>
                    </div>
                  ))}
                </div>
              </div>

              <div className="p-5 rounded-xl bg-[#111827] border border-slate-800 space-y-3">
                <h2 className="font-medium text-slate-100">Provider Attempts</h2>
                <div className="space-y-2 text-xs">
                  {payment.attempts.map((a) => (
                    <div key={a.id} className="flex items-center justify-between py-2 border-b border-slate-800/70">
                      <div>
                        <span className="font-mono text-sky-400">{a.kind}</span> —{" "}
                        <span className="font-mono text-slate-200">{a.status}</span>
                        <div className="text-slate-500 font-mono">{a.providerReference ?? a.errorCode ?? "—"}</div>
                      </div>
                      <span className="text-slate-500">{new Date(a.createdAt).toLocaleTimeString()}</span>
                    </div>
                  ))}
                </div>
              </div>
            </div>
          </>
        )}
      </div>
    </AppShell>
  );
}
