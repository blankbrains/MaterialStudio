import { render, renderHook, type RenderOptions } from "@testing-library/react";
import type { ReactElement, ReactNode } from "react";
import { beforeEach } from "vitest";
import { useAuthStore } from "@/stores/authStore";
import { useTaskStore } from "@/stores/taskStore";

export function resetStores() {
  useTaskStore.getState().reset();
  useAuthStore.setState({ user: null, status: "anonymous", epoch: 0 });
}

export function Wrapper({ children }: { children: ReactNode }) {
  return <>{children}</>;
}

export function renderWithProviders(ui: ReactElement, options?: RenderOptions) {
  return render(ui, { wrapper: Wrapper, ...options });
}

export function renderHookWithStore<T>(hook: () => T) {
  return renderHook(hook, { wrapper: Wrapper });
}

beforeEach(() => {
  resetStores();
});
