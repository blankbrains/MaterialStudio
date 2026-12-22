import Link from "next/link";

export default function NotFound() {
  return (
    <div className="mx-auto max-w-lg py-20 text-center">
      <p className="text-5xl font-bold text-dim">404</p>
      <h1 className="mt-3 text-xl font-semibold">页面不存在</h1>
      <p className="mt-2 text-sm text-muted">你访问的页面可能已移动或被删除。</p>
      <Link href="/" className="mt-5 inline-block rounded-lg bg-accent px-4 py-2 text-sm font-medium text-accent-ink hover:bg-accent-hover">
        返回首页
      </Link>
    </div>
  );
}
