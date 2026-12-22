"use client";

export function SkeletonCard() {
  return (
    <div className="overflow-hidden rounded-2xl border border-line bg-card" data-testid="skeleton-card" aria-hidden>
      <div className="ms-skeleton aspect-[4/3] w-full" />
      <div className="space-y-2 p-3.5">
        <div className="ms-skeleton h-4 w-2/3 rounded" />
        <div className="ms-skeleton h-3 w-1/3 rounded" />
      </div>
    </div>
  );
}

export function SkeletonGrid({ count = 6 }: { count?: number }) {
  return (
    <div className="grid grid-cols-2 gap-4 md:grid-cols-3 lg:grid-cols-4" data-testid="skeleton-grid">
      {Array.from({ length: count }, (_, i) => (
        <SkeletonCard key={i} />
      ))}
    </div>
  );
}

export function SkeletonLines({ lines = 3 }: { lines?: number }) {
  return (
    <div className="space-y-2" aria-hidden>
      {Array.from({ length: lines }, (_, i) => (
        <div key={i} className="ms-skeleton h-4 rounded" style={{ width: `${90 - i * 15}%` }} />
      ))}
    </div>
  );
}
