"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import {
  Activity,
  ArrowLeftRight,
  BookOpen,
  Code2,
  CreditCard,
  LayoutDashboard,
  LogOut,
  Menu,
  RotateCcw,
  ShieldAlert,
  X,
} from "lucide-react";
import { apiFetch } from "@/lib/api";

interface UserMe {
  id: string;
  email: string;
  role: string;
  merchantId: string | null;
}

const NAV_ITEMS = [
  { href: "/overview", label: "Overview", icon: LayoutDashboard },
  { href: "/payments", label: "Payments", icon: CreditCard },
  { href: "/ledger", label: "Ledger", icon: BookOpen },
  { href: "/refunds", label: "Refunds", icon: RotateCcw },
  { href: "/developers", label: "Developers", icon: Code2 },
  { href: "/reliability", label: "Reliability", icon: Activity },
  { href: "/admin", label: "Admin", icon: ShieldAlert },
];

export function AppShell({ children }: { children: React.ReactNode }) {
  const pathname = usePathname();
  const router = useRouter();
  const [user, setUser] = useState<UserMe | null>(null);
  const [mobileOpen, setMobileOpen] = useState(false);

  useEffect(() => {
    apiFetch<UserMe>("/auth/me")
      .then(setUser)
      .catch(() => router.push("/login"));
  }, [router]);

  async function handleLogout() {
    await apiFetch("/auth/logout", { method: "POST" }).catch(() => {});
    router.push("/login");
  }

  return (
    <div className="min-h-screen flex flex-col md:flex-row bg-[#090d16]">
      {/* Mobile Header */}
      <header className="md:hidden flex items-center justify-between px-4 py-3 border-b border-slate-800 bg-[#111827]">
        <Link href="/overview" className="flex items-center gap-2 font-semibold text-slate-100">
          <ArrowLeftRight className="w-5 h-5 text-emerald-400" />
          <span>LedgerFlow</span>
        </Link>
        <button
          onClick={() => setMobileOpen(!mobileOpen)}
          aria-label="Toggle navigation"
          className="p-1.5 rounded-lg border border-slate-700 text-slate-300"
        >
          {mobileOpen ? <X className="w-5 h-5" /> : <Menu className="w-5 h-5" />}
        </button>
      </header>

      {/* Sidebar */}
      <aside
        className={`${
          mobileOpen ? "block" : "hidden"
        } md:flex md:w-64 md:flex-col md:fixed md:inset-y-0 border-r border-slate-800 bg-[#111827] z-30`}
      >
        <div className="hidden md:flex items-center gap-2.5 px-5 py-5 border-b border-slate-800">
          <div className="w-8 h-8 rounded-lg bg-emerald-500/15 border border-emerald-500/30 flex items-center justify-center">
            <ArrowLeftRight className="w-4 h-4 text-emerald-400" />
          </div>
          <div>
            <div className="font-semibold tracking-tight text-slate-100">LedgerFlow</div>
            <div className="text-[11px] font-mono text-slate-400">INR DOUBLE-ENTRY</div>
          </div>
        </div>

        <nav className="flex-1 px-3 py-4 space-y-1">
          {NAV_ITEMS.map((item) => {
            const active = pathname === item.href || pathname.startsWith(item.href + "/");
            const Icon = item.icon;
            return (
              <Link
                key={item.href}
                href={item.href}
                onClick={() => setMobileOpen(false)}
                className={`flex items-center gap-3 px-3 py-2 rounded-lg text-sm font-medium transition-colors ${
                  active
                    ? "bg-emerald-500/10 text-emerald-400 border border-emerald-500/20"
                    : "text-slate-400 hover:text-slate-100 hover:bg-slate-800/60"
                }`}
              >
                <Icon className="w-4 h-4 shrink-0" />
                <span>{item.label}</span>
              </Link>
            );
          })}
        </nav>

        <div className="p-4 border-t border-slate-800 space-y-3">
          {user && (
            <div className="px-2">
              <div className="text-xs font-medium text-slate-200 truncate">{user.email}</div>
              <div className="text-[11px] font-mono text-sky-400">{user.role}</div>
            </div>
          )}
          <button
            onClick={handleLogout}
            className="w-full flex items-center gap-2 px-3 py-2 rounded-lg text-xs font-medium text-slate-400 hover:text-rose-400 hover:bg-slate-800/60 transition-colors"
          >
            <LogOut className="w-4 h-4" />
            <span>Sign out</span>
          </button>
        </div>
      </aside>

      <main className="flex-1 md:pl-64 min-w-0">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-6">{children}</div>
      </main>
    </div>
  );
}
