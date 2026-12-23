import type { Metadata } from "next";
import { Inter, JetBrains_Mono } from "next/font/google";
import "./globals.css";

const inter = Inter({ subsets: ["latin"], variable: "--font-sans" });
const mono = JetBrains_Mono({ subsets: ["latin"], variable: "--font-mono" });

export const metadata: Metadata = {
  title: "LedgerFlow — Payment Infrastructure & Double-Entry Ledger",
  description: "Simulated distributed payment processor, double-entry ledger, outbox, and webhooks.",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en" className={`${inter.variable} ${mono.variable} dark`}>
      <body className="min-h-screen bg-[#090d16] text-slate-50 antialiased font-sans">
        {children}
      </body>
    </html>
  );
}
