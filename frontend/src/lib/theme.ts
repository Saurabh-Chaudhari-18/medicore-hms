"use client";

import { useSyncExternalStore } from "react";
import { DEFAULT_THEME, STORAGE_KEY, type UiTheme } from "./theme-config";

export { DEFAULT_THEME, themeNames, type UiTheme } from "./theme-config";

const listeners = new Set<() => void>();

function read(): UiTheme {
  const t = document.documentElement.dataset.theme;
  return t === "classic" || t === "register" ? t : DEFAULT_THEME;
}

export function useTheme(): UiTheme {
  return useSyncExternalStore(
    (cb) => {
      listeners.add(cb);
      return () => listeners.delete(cb);
    },
    read,
    () => DEFAULT_THEME,
  );
}

/** Switch this browser to a design. Passing the build default clears the override. */
export function setTheme(theme: UiTheme) {
  document.documentElement.dataset.theme = theme;
  try {
    if (theme === DEFAULT_THEME) localStorage.removeItem(STORAGE_KEY);
    else localStorage.setItem(STORAGE_KEY, theme);
  } catch {
    /* private mode: the switch lasts until the tab closes */
  }
  listeners.forEach((cb) => cb());
}
