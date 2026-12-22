"use client";

import { useCallback, useEffect, useState } from "react";
import { CategoryTabs } from "@/components/CategoryTabs";
import { EmptyState } from "@/components/EmptyState";
import { ErrorState } from "@/components/ErrorState";
import { SkeletonGrid } from "@/components/Skeleton";
import { TemplateCard } from "@/components/TemplateCard";
import { api } from "@/lib/api";
import { errorMessage } from "@/lib/errors";
import type { TemplateCard as TemplateCardType } from "@/types/api";

export default function TemplateListPage() {
  const [category, setCategory] = useState<string | null>(null);
  const [categories, setCategories] = useState<string[]>([]);
  const [items, setItems] = useState<TemplateCardType[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [reloadNonce, setReloadNonce] = useState(0);

  const load = useCallback(
    (cat: string | null, signal?: AbortSignal, silent = false) => {
      if (!silent) setLoading(true);
      setError(null);
      api
        .listTemplates(cat, signal)
        .then((res) => {
          setCategories(res.categories);
          setItems(res.items);
          setLoading(false);
        })
        .catch((e) => {
          if (signal?.aborted) return;
          setError(errorMessage(e));
          setLoading(false);
        });
    },
    [],
  );

  useEffect(() => {
    const ctrl = new AbortController();
    // 分类切换：保留旧列表（静默加载）避免闪烁；首次加载显示骨架
    load(category, ctrl.signal, items.length > 0);
    return () => ctrl.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [category, reloadNonce]);

  const handleCategory = (next: string | null) => {
    setCategory(next);
    if (typeof window !== "undefined") {
      const url = new URL(window.location.href);
      if (next) url.searchParams.set("category", next);
      else url.searchParams.delete("category");
      window.history.replaceState(null, "", url.toString());
    }
  };

  return (
    <div className="space-y-5">
      <section className="space-y-1.5">
        <h1 className="text-2xl font-semibold tracking-tight">模板广场</h1>
        <p className="text-sm text-muted">选择一个模板，上传图片素材，提交后可在任务中心查看制作进度与结果。</p>
      </section>

      {categories.length > 0 && (
        <CategoryTabs categories={categories} active={category} onChange={handleCategory} />
      )}

      {loading && items.length === 0 && (
        <div aria-busy="true" aria-label="模板加载中">
          <SkeletonGrid count={8} />
        </div>
      )}

      {!loading && error && (
        <ErrorState title="模板加载失败" message={error} onRetry={() => setReloadNonce((n) => n + 1)} />
      )}

      {!loading && !error && items.length === 0 && (
        <EmptyState
          title="该分类暂无模板"
          description="换一个分类看看，或稍后再来。"
          actionHref="/"
          actionLabel="查看全部模板"
        />
      )}

      {items.length > 0 && !error && (
        <div
          className={`grid grid-cols-2 gap-4 md:grid-cols-3 lg:grid-cols-4 ${loading ? "opacity-70 transition-opacity" : ""}`}
          data-testid="template-grid"
        >
          {items.map((t) => (
            <TemplateCard key={t.id} template={t} />
          ))}
        </div>
      )}
    </div>
  );
}
