import axios, { AxiosError } from 'axios';
import type { ApiErrorResponse } from '@/types/api';

const STORAGE_KEY = 'tomato_live_session';

export const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL ?? (import.meta.env.PROD ? '' : 'http://localhost:8080')).replace(/\/+$/, '');

export function getStoredToken(): string | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as { token?: string; expiresAt?: number };
    if (!parsed.token) return null;
    if (parsed.expiresAt && Date.now() >= parsed.expiresAt) {
      localStorage.removeItem(STORAGE_KEY);
      return null;
    }
    return parsed.token;
  } catch {
    return null;
  }
}

export class NormalizedApiError extends Error {
  status: number;
  errorCode: string;
  path?: string;

  constructor(status: number, errorCode: string, message: string, path?: string) {
    super(message);
    this.name = 'NormalizedApiError';
    this.status = status;
    this.errorCode = errorCode;
    this.path = path;
  }
}

export const apiClient = axios.create({
  baseURL: API_BASE_URL,
  timeout: 15000,
  headers: {
    'Content-Type': 'application/json',
  },
});

apiClient.interceptors.request.use((config) => {
  const token = getStoredToken();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

apiClient.interceptors.response.use(
  (response) => response,
  (error: AxiosError<ApiErrorResponse>) => {
    if (!error.response) {
      return Promise.reject(
        new NormalizedApiError(0, 'NETWORK_ERROR', 'Unable to reach Tomato Live backend. Check your connection.')
      );
    }

    const { status, data } = error.response;
    if (status === 401 && !error.config?.url?.includes('/api/auth/')) {
      localStorage.removeItem(STORAGE_KEY);
      window.dispatchEvent(new CustomEvent('tomato:session-expired'));
    }

    const message = data?.message || error.message || `Request failed with status ${status}`;
    const errorCode = data?.error || `HTTP_${status}`;
    return Promise.reject(new NormalizedApiError(status, errorCode, message, data?.path));
  }
);

export function extractErrorMessage(err: unknown): string {
  if (err instanceof NormalizedApiError) return err.message;
  if (err instanceof Error) return err.message;
  return 'An unexpected error occurred';
}
