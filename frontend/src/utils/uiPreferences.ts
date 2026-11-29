const keyPrefix = 'smart_patch_ui.';

export function readUiPreference(key: string): unknown {
  try {
    const stored = localStorage.getItem(keyPrefix + key);
    return stored === null ? undefined : JSON.parse(stored);
  } catch {
    return undefined;
  }
}

export function writeUiPreference(key: string, value: unknown) {
  try {
    localStorage.setItem(keyPrefix + key, JSON.stringify(value));
  } catch {
    // Keep the current layout usable when browser storage is unavailable.
  }
}
