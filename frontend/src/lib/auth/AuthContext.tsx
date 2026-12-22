import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import type { AuthResponse, UserRole } from '@/types/api';

const STORAGE_KEY = 'tomato_live_session';

export interface AuthSession {
  token: string;
  userId: string;
  actorId: string;
  email: string;
  role: UserRole;
  expiresAt: number;
}

interface AuthContextValue {
  session: AuthSession | null;
  isAuthenticated: boolean;
  sessionExpired: boolean;
  setSessionFromAuth: (auth: AuthResponse) => void;
  logout: () => void;
  clearExpiredFlag: () => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

function loadInitialSession(): AuthSession | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as AuthSession;
    if (!parsed.token || !parsed.role || (parsed.expiresAt && Date.now() >= parsed.expiresAt)) {
      localStorage.removeItem(STORAGE_KEY);
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

export function roleHomePath(role: UserRole): string {
  switch (role) {
    case 'CUSTOMER':
      return '/customer';
    case 'RESTAURANT':
      return '/restaurant';
    case 'RIDER':
      return '/rider';
    case 'ADMIN':
      return '/admin';
  }
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [session, setSession] = useState<AuthSession | null>(() => loadInitialSession());
  const [sessionExpired, setSessionExpired] = useState(false);

  const logout = useCallback(() => {
    localStorage.removeItem(STORAGE_KEY);
    setSession(null);
  }, []);

  const setSessionFromAuth = useCallback((auth: AuthResponse) => {
    const next: AuthSession = {
      token: auth.token,
      userId: auth.userId,
      actorId: auth.actorId,
      email: auth.email,
      role: auth.role,
      expiresAt: Date.now() + auth.expiresInSeconds * 1000,
    };
    localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
    setSession(next);
    setSessionExpired(false);
  }, []);

  const clearExpiredFlag = useCallback(() => setSessionExpired(false), []);

  useEffect(() => {
    const onExpired = () => {
      localStorage.removeItem(STORAGE_KEY);
      setSession(null);
      setSessionExpired(true);
    };
    window.addEventListener('tomato:session-expired', onExpired);
    return () => window.removeEventListener('tomato:session-expired', onExpired);
  }, []);

  const value = useMemo<AuthContextValue>(
    () => ({
      session,
      isAuthenticated: Boolean(session),
      sessionExpired,
      setSessionFromAuth,
      logout,
      clearExpiredFlag,
    }),
    [session, sessionExpired, setSessionFromAuth, logout, clearExpiredFlag]
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used inside AuthProvider');
  }
  return ctx;
}
