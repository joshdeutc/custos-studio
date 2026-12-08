"use client";

import React from "react";
import { motion } from "framer-motion";
import { Code2, Mail, Smartphone } from "lucide-react";
import { SITE_CONFIG } from "@/lib/constants";

export function FinalCtaSection() {
  const earlyAccessMailto = `mailto:${SITE_CONFIG.legal.email}?subject=${encodeURIComponent(
    "[Custos] Google Play Early Access Request"
  )}&body=${encodeURIComponent(
    "Hello,\n\nI would like to join the Custos Early Access program on Google Play.\nGoogle Play email address:\nAndroid device model:"
  )}`;

  return (
    <section
      id="early-access"
      className="scroll-mt-24 bg-[#FAFAFA] py-20 sm:py-24 dark:bg-[#0C0C10]"
    >
      <div className="mx-auto max-w-5xl px-4 sm:px-6 lg:px-8">
        <motion.div
          initial={{ opacity: 0, y: 16 }}
          whileInView={{ opacity: 1, y: 0 }}
          viewport={{ once: true, amount: 0.25 }}
          transition={{ duration: 0.45, ease: [0.22, 1, 0.36, 1] as const }}
          className="relative overflow-hidden rounded-3xl border border-indigo-200/80 bg-gradient-to-br from-slate-950 via-slate-900 to-indigo-950 px-6 py-12 text-center shadow-2xl sm:px-12 sm:py-16 dark:border-indigo-500/30"
        >
          <div
            aria-hidden="true"
            className="pointer-events-none absolute -right-24 -top-24 h-64 w-64 rounded-full bg-indigo-500/20 blur-3xl"
          />
          <div
            aria-hidden="true"
            className="pointer-events-none absolute -bottom-24 -left-24 h-64 w-64 rounded-full bg-purple-500/20 blur-3xl"
          />

          <div className="relative mx-auto max-w-2xl">
            <div className="inline-flex items-center gap-2 rounded-full border border-indigo-400/30 bg-indigo-500/15 px-4 py-1.5 text-sm font-medium text-indigo-200">
              <Smartphone className="h-4 w-4" />
              <span>Coming soon to Google Play Store</span>
            </div>

            <h2 className="mt-5 text-3xl font-bold tracking-tight text-white sm:text-4xl lg:text-[2.6rem]">
              Ready to take back control of your attention?
            </h2>
            <p className="mt-4 text-base leading-relaxed text-slate-300 sm:text-lg">
              Custos is rolling out on the Google Play Store (Closed Testing /
              Early Access). Request early access by email or explore our
              MIT-licensed releases on GitHub.
            </p>

            <div className="mt-8 flex flex-col justify-center gap-3.5 sm:flex-row">
              <a
                href={earlyAccessMailto}
                className="inline-flex items-center justify-center gap-2 rounded-xl bg-white px-7 py-4 text-base font-semibold text-slate-950 shadow-sm transition-all hover:bg-indigo-50"
              >
                <Mail className="h-4 w-4 text-indigo-600" />
                <span>Join Google Play Early Access</span>
              </a>

              <a
                href={SITE_CONFIG.githubReleasesUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="inline-flex items-center justify-center gap-2 rounded-xl border border-white/20 bg-white/10 px-7 py-4 text-base font-semibold text-white backdrop-blur transition-colors hover:bg-white/15"
              >
                <Code2 className="h-4 w-4" />
                <span>View GitHub Releases (MIT)</span>
              </a>
            </div>

            <p className="mt-6 text-sm text-slate-400">
              Android 8.0+ required · Open Source (MIT)
            </p>
          </div>
        </motion.div>
      </div>
    </section>
  );
}
