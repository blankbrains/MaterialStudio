"use client";

export function CategoryTabs({
  categories,
  active,
  onChange,
}: {
  categories: string[];
  active: string | null;
  onChange: (category: string | null) => void;
}) {
  const all: (string | null)[] = [null, ...categories];
  return (
    <div className="flex flex-wrap items-center gap-2" role="tablist" aria-label="模板分类">
      {all.map((c) => {
        const selected = c === active;
        return (
          <button
            key={c ?? "all"}
            type="button"
            role="tab"
            aria-selected={selected}
            onClick={() => onChange(c)}
            className={`rounded-full px-3.5 py-1.5 text-sm transition-colors ${
              selected
                ? "bg-card font-medium text-ink ring-1 ring-white/15"
                : "text-muted hover:bg-card/70 hover:text-ink"
            }`}
          >
            {c ?? "全部"}
          </button>
        );
      })}
    </div>
  );
}
