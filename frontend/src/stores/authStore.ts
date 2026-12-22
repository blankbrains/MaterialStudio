import { create } from "zustand";
import { api, type AuthUser } from "@/lib/api";
import { useTaskStore } from "./taskStore";

export interface AuthState {
  user: AuthUser | null;
  status: "loading" | "authenticated" | "anonymous";
  /** 代次：用户变化/登出时递增，用于丢弃旧用户的迟到响应 */
  epoch: number;
  bootstrap: () => Promise<void>;
  login: (username: string, password: string) => Promise<void>;
  logout: () => Promise<void>;
  setUser: (user: AuthUser | null) => void;
}

export const useAuthStore = create<AuthState>((set, get) => ({
  user: null,
  status: "loading",
  epoch: 0,

  async bootstrap() {
    try {
      const res = await api.me();
      if (res.authenticated && res.user) {
        set({ user: res.user, status: "authenticated" });
      } else {
        set({ user: null, status: "anonymous" });
      }
    } catch {
      set({ user: null, status: "anonymous" });
    }
  },

  async login(username, password) {
    const res = await api.login(username, password);
    const nextEpoch = get().epoch + 1;
    useTaskStore.getState().reset();
    set({ user: res.user, status: "authenticated", epoch: nextEpoch });
  },

  async logout() {
    try {
      await api.logout();
    } finally {
      const nextEpoch = get().epoch + 1;
      useTaskStore.getState().reset();
      set({ user: null, status: "anonymous", epoch: nextEpoch });
    }
  },

  setUser(user) {
    set({ user, status: user ? "authenticated" : "anonymous", epoch: get().epoch + 1 });
  },
}));
