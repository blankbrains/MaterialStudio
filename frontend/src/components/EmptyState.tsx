"use client";

import Link from "next/link";
import type { ReactNode } from "react";

export function EmptyState({
  title,
  description,
  actionHref,
  actionLabel,
  children,
}: {
  title: string;
  description?: string;
  actionHref?: string;
  actionLabel?: string;
  children?: ReactNode;
}) {
  return (
    <div
      className="flex flex-col items-center justify-center gap-3 rounded-2xl border border-dashed border-line bg-card/40 px-6 py-14 text-center"
      data-testid="empty-state"
    >
      <div className="flex h-12 w-12 items-center justify-center rounded-full bg-card text-xl text-dim" aria-hidden>
        ◌
      </div>
      <p className="text-base font-medium">{title}</p>
      {description && <p className="max-w-md text-sm text-muted">{description}</p>}
      {actionHref && actionLabel && (
        <Link href={actionHref} className="mt-2 rounded-lg bg-accent px-4 py-2 text-sm font-medium text-accent-ink hover:bg-accent-hover">
          {actionLabel}
        </Link>
      )}
      {children}
    </div>
  );
}
