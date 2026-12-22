"use client";

import Link from "next/link";
import { useState } from "react";
import type { TemplateCard as TemplateCardType } from "@/types/api";

export function TemplateCard({ template }: { template: TemplateCardType }) {
  const [imgFailed, setImgFailed] = useState(false);
  const accent =
    template.category === "创意图片"
      ? "from-[#1d4e7e] to-[#f0aa5a]"
      : template.category === "节日贺卡"
        ? "from-[#78141e] to-[#1e5a32]"
        : template.category === "宠物生活"
          ? "from-[#c49a6c] to-[#6f4a2c]"
          : "from-[#126096] to-[#78c8dc]";

  return (
    <Link
      href={`/templates/${template.id}`}
      className="group overflow-hidden rounded-2xl border border-line bg-card transition-all hover:-translate-y-0.5 hover:border-white/20 hover:shadow-lg hover:shadow-black/30 focus-visible:outline focus-visible:outline-2 focus-visible:outline-accent"
      data-testid={`template-card-${template.id}`}
    >
      <div className={`relative aspect-[4/3] w-full overflow-hidden bg-gradient-to-br ${accent}`}>
        {!imgFailed ? (
          <img
            src={template.coverUrl}
            alt={`${template.title} 封面`}
            className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-[1.03]"
            onError={() => setImgFailed(true)}
            loading="lazy"
          />
        ) : (
          <div className="flex h-full w-full items-center justify-center text-2xl font-semibold text-white/80">
            {template.title}
          </div>
        )}
        <div className="absolute inset-x-0 bottom-0 bg-gradient-to-t from-black/80 via-black/30 to-transparent px-3 pb-2 pt-8">
          <p className="text-sm font-semibold text-white drop-shadow">{template.title}</p>
        </div>
        <span className="absolute left-2.5 top-2.5 rounded-full bg-black/55 px-2 py-0.5 text-[11px] text-white/90 backdrop-blur">
          {template.category}
        </span>
      </div>
      <div className="flex items-center justify-between gap-2 p-3.5">
        <p className="line-clamp-2 text-xs text-muted">{template.description}</p>
        <span className="shrink-0 rounded-md bg-white/5 px-2 py-1 text-[11px] text-ink/80">需 {template.requiredImageCount} 张图</span>
      </div>
    </Link>
  );
}
