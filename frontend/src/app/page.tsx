import Link from "next/link";
import { ArrowLeftRight, CheckCircle2, Lock, Server, ShieldCheck, Webhook } from "lucide-react";

const API_DOCS_URL =
  (process.env.NEXT_PUBLIC_API_BASE_URL ?? "http://localhost:8080/api/v1").replace(/\/api\/v1$/, "") +
  "/swagger-ui.html";

export default function LandingPage() {
  return (
    <div className="min-h-screen bg-[#090d16] text-slate-100">
      <header className="border-b border-slate-800/80 bg-[#090d16]/90 backdrop-blur sticky top-0 z-20">
        <div className="max-w-6xl mx-auto px-4 sm:px-6 py-4 flex items-center justify-between">
          <div className="flex items-center gap-2.5 font-semibold text-lg">
            <ArrowLeftRight className="w-5 h-5 text-emerald-400" />
            <span>LedgerFlow</span>
          </div>
          <div className="flex items-center gap-3">
            <a
              href={API_DOCS_URL}
              target="_blank"
              rel="noreferrer"
              className="text-sm text-slate-400 hover:text-slate-100 px-3 py-1.5"
            >
              API Docs
            </a>
            <Link
              href="/login"
              className="text-sm text-slate-200 hover:text-white px-3 py-1.5 rounded-lg border border-slate-700"
            >
              Sign in
            </Link>
            <Link
              href="/register"
              className="text-sm font-medium bg-emerald-500 hover:bg-emerald-400 text-slate-950 px-4 py-1.5 rounded-lg transition-colors"
            >
              Get started
            </Link>
          </div>
        </div>
      </header>

      <main className="max-w-6xl mx-auto px-4 sm:px-6 py-16 space-y-20">
        <section className="max-w-3xl space-y-6">
          <div className="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-emerald-500/10 border border-emerald-500/20 text-emerald-400 text-xs font-mono">
            SIMULATED PAYMENT PROCESSOR &amp; DOUBLE-ENTRY LEDGER
          </div>
          <h1 className="text-4xl sm:text-5xl font-bold tracking-tight text-white leading-tight">
            Payment infrastructure engineered for{" "}
            <span className="text-emerald-400">zero-drift accounting</span>.
          </h1>
          <p className="text-lg text-slate-400 leading-relaxed">
            Authorize, capture, settle, and refund in integer paise (INR) backed by immutable
            PostgreSQL double-entry journals, two-phase idempotency, transactional outbox Kafka
            streaming, and HMAC-signed webhooks.
          </p>
          <div className="flex flex-wrap gap-3 pt-2">
            <Link
              href="/register"
              className="px-5 py-2.5 rounded-lg bg-emerald-500 hover:bg-emerald-400 text-slate-950 font-semibold text-sm transition-colors"
            >
              Create merchant account
            </Link>
            <Link
              href="/login"
              className="px-5 py-2.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-100 font-medium text-sm border border-slate-700 transition-colors"
            >
              Open developer console
            </Link>
          </div>
        </section>

        <section className="grid grid-cols-1 md:grid-cols-3 gap-5">
          {[
            {
              icon: Lock,
              title: "Database-Enforced Ledger",
              desc: "Deferred constraint triggers verify debits equal credits on every commit. UPDATE and DELETE are blocked by triggers and DB role grants.",
            },
            {
              icon: ShieldCheck,
              title: "Two-Phase Idempotency",
              desc: "Unique (merchant_id, operation, key) claims intent before provider I/O. 100 concurrent identical requests produce exactly 1 payment.",
            },
            {
              icon: Webhook,
              title: "Outbox + Signed Webhooks",
              desc: "Per-payment ordered Kafka outbox, consumer deduplication, AES-GCM encrypted secrets, HMAC-SHA256 signatures, and SSRF protection.",
            },
          ].map((f) => {
            const Icon = f.icon;
            return (
              <div
                key={f.title}
                className="p-6 rounded-xl bg-[#111827] border border-slate-800 space-y-3"
              >
                <Icon className="w-6 h-6 text-emerald-400" />
                <h2 className="font-semibold text-slate-100">{f.title}</h2>
                <p className="text-sm text-slate-400 leading-relaxed">{f.desc}</p>
              </div>
            );
          })}
        </section>

        <section className="p-6 sm:p-8 rounded-xl bg-[#111827] border border-slate-800 space-y-4">
          <div className="flex items-center gap-2 text-sky-400 text-sm font-mono">
            <Server className="w-4 h-4" />
            <span>MODULAR MONOLITH ARCHITECTURE</span>
          </div>
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4 text-sm">
            {[
              "Spring Boot 4.2.1 + Modulith",
              "PostgreSQL 18.7 + Flyway",
              "Apache Kafka 4.4.0 (KRaft)",
              "Redis 8.12.2 + Prometheus",
            ].map((item) => (
              <div key={item} className="flex items-center gap-2 text-slate-300">
                <CheckCircle2 className="w-4 h-4 text-emerald-400 shrink-0" />
                <span>{item}</span>
              </div>
            ))}
          </div>
        </section>
      </main>
    </div>
  );
}
