export interface UserProfile {
  id: number;
  username: string;
  name: string;
  role: string;
  menuPaths?: string;
  active: boolean;
  passwordChangeRequired?: boolean;
}

export function readUser(): UserProfile | null {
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
