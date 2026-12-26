import { defineStore } from 'pinia';
import http from '../api/http';

interface UserProfile {
  id: number;
  username: string;
  name: string;
  role: string;
  menuPaths?: string;
  active: boolean;
  passwordChangeRequired?: boolean;
}

interface LoginResponse {
  token: string;
  user: UserProfile;
}

function readUser(): UserProfile | null {
  const raw = localStorage.getItem('smart_patch_user');
  if (!raw) {
    return null;
  }
  try {
    return JSON.parse(raw) as UserProfile;
  } catch {
    return null;
  }
}

export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: localStorage.getItem('smart_patch_token') || '',
    profileLoaded: false,
    user: readUser()
  }),
  getters: {
    canWrite: (state) => ['SUPER_ADMIN', 'ADMIN'].includes(state.user?.role || ''),
    isLoggedIn: (state) => Boolean(state.token)
  },
  actions: {
    async login(username: string, password: string) {
      const { data } = await http.post<LoginResponse>('/auth/login', { username, password });
      this.token = data.token;
      this.setUser(data.user);
      localStorage.setItem('smart_patch_token', data.token);
    },
    async fetchMe() {
      const { data } = await http.get<UserProfile>('/auth/me');
      this.setUser(data);
    },
    setUser(user: UserProfile) {
      this.profileLoaded = true;
      this.user = user;
      localStorage.setItem('smart_patch_user', JSON.stringify(user));
    },
    logout() {
      this.token = '';
      this.profileLoaded = false;
      this.user = null;
      localStorage.removeItem('smart_patch_token');
      localStorage.removeItem('smart_patch_user');
    }
  }
});
