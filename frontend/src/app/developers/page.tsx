"use client";

import { useEffect, useState } from "react";
import { AppShell } from "@/components/AppShell";
import { apiFetch } from "@/lib/api";

interface ApiKey {
  id: string;
  prefix: string;
  name: string;
  status: string;
  lastUsedAt: string | null;
}

interface WebhookEndpoint {
  id: string;
  url: string;
  secretLast4: string | null;
  status: string;
  eventTypes: string[];
}

export default function DevelopersPage() {
  const [keys, setKeys] = useState<ApiKey[]>([]);
  const [webhooks, setWebhooks] = useState<WebhookEndpoint[]>([]);
  const [keyName, setKeyName] = useState("");
  const [newToken, setNewToken] = useState("");
  const [hookUrl, setHookUrl] = useState("https://example.com/webhooks/ledgerflow");
  const [newHookSecret, setNewHookSecret] = useState("");
  const [error, setError] = useState("");

  async function load() {
    const [k, w] = await Promise.all([
      apiFetch<ApiKey[]>("/api-keys"),
      apiFetch<WebhookEndpoint[]>("/webhook-endpoints"),
    ]);
    setKeys(k);
    setWebhooks(w);
  }

  useEffect(() => {
    load().catch(() => {});
  }, []);

  async function createKey(e: React.FormEvent) {
    e.preventDefault();
    setError("");
    try {
      const res = await apiFetch<{ token: string }>("/api-keys", {
        method: "POST",
        body: JSON.stringify({ name: keyName }),
      });
      setNewToken(res.token);
      setKeyName("");
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to create API key");
    }
  }

  async function revokeKey(id: string) {
    await apiFetch(`/api-keys/${id}/revoke`, { method: "POST" });
    await load();
  }

  async function createWebhook(e: React.FormEvent) {
    e.preventDefault();
    setError("");
    try {
      const res = await apiFetch<{ secret: string }>("/webhook-endpoints", {
        method: "POST",
        body: JSON.stringify({
          url: hookUrl,
          event_types: ["PaymentCaptured", "PaymentDeclined", "RefundCompleted"],
        }),
      });
      setNewHookSecret(res.secret);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to register webhook");
    }
  }

  return (
    <AppShell>
      <div className="space-y-8">
        <div>
          <h1 className="text-2xl font-semibold text-white">Developers</h1>
          <p className="text-sm text-slate-400">API keys, HMAC-SHA256 webhooks, and OpenAPI reference</p>
        </div>

        {error && <div className="p-3 rounded-lg bg-rose-500/10 border border-rose-500/30 text-rose-400 text-sm">{error}</div>}

        {newToken && (
          <div className="p-4 rounded-xl bg-emerald-500/10 border border-emerald-500/30 space-y-1">
            <div className="text-xs font-semibold text-emerald-400">API Key Created (shown once):</div>
            <div className="font-mono text-xs text-white break-all">{newToken}</div>
          </div>
        )}

        {newHookSecret && (
          <div className="p-4 rounded-xl bg-sky-500/10 border border-sky-500/30 space-y-1">
            <div className="text-xs font-semibold text-sky-400">Webhook Signing Secret (shown once):</div>
            <div className="font-mono text-xs text-white break-all">{newHookSecret}</div>
          </div>
        )}

        <section className="p-5 rounded-xl bg-[#111827] border border-slate-800 space-y-4">
          <h2 className="font-medium text-slate-100">API Keys</h2>
          <form onSubmit={createKey} className="flex flex-wrap gap-2">
            <input
              type="text"
              required
              placeholder="Key name (e.g. backend-prod)"
              value={keyName}
              onChange={(e) => setKeyName(e.target.value)}
              className="flex-1 min-w-48 px-3 py-2 rounded-lg bg-[#090d16] border border-slate-700 text-sm text-white"
            />
            <button type="submit" className="px-4 py-2 rounded-lg bg-emerald-500 text-slate-950 font-semibold text-sm">
              Create Key
            </button>
          </form>
          <div className="divide-y divide-slate-800/70 text-sm">
            {keys.map((k) => (
              <div key={k.id} className="py-3 flex flex-wrap items-center justify-between gap-2">
                <div>
                  <span className="font-medium text-slate-200">{k.name}</span>{" "}
                  <span className="font-mono text-xs text-slate-400">({k.prefix}...)</span>
                </div>
                <div className="flex items-center gap-3">
                  <span className="text-xs font-mono text-slate-400">{k.status}</span>
                  {k.status === "ACTIVE" && (
                    <button
                      onClick={() => revokeKey(k.id)}
                      className="text-xs text-rose-400 hover:underline"
                    >
                      Revoke
                    </button>
                  )}
                </div>
              </div>
            ))}
          </div>
        </section>

        <section className="p-5 rounded-xl bg-[#111827] border border-slate-800 space-y-4">
          <h2 className="font-medium text-slate-100">Webhook Endpoints</h2>
          <form onSubmit={createWebhook} className="flex flex-wrap gap-2">
            <input
              type="url"
              required
              value={hookUrl}
              onChange={(e) => setHookUrl(e.target.value)}
              className="flex-1 min-w-64 px-3 py-2 rounded-lg bg-[#090d16] border border-slate-700 text-sm text-white font-mono"
            />
            <button type="submit" className="px-4 py-2 rounded-lg bg-sky-500 text-slate-950 font-semibold text-sm">
              Register Endpoint
            </button>
          </form>
          <div className="divide-y divide-slate-800/70 text-sm">
            {webhooks.map((w) => (
              <div key={w.id} className="py-3 flex flex-wrap items-center justify-between gap-2">
                <div>
                  <div className="font-mono text-xs text-sky-400 break-all">{w.url}</div>
                  <div className="text-xs text-slate-500">{w.eventTypes.join(", ")}</div>
                </div>
                <span className="text-xs font-mono text-slate-400">
                  {w.status} {w.secretLast4 ? `••••${w.secretLast4}` : ""}
                </span>
              </div>
            ))}
          </div>
        </section>
      </div>
    </AppShell>
  );
}
