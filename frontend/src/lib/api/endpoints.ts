import { apiClient, API_BASE_URL } from './client';
import type {
  AuthResponse,
  CreateOrderPayload,
  DelayClassificationResult,
  LoginPayload,
  OpsOfferRecord,
  OpsOverviewResponse,
  OpsPaymentRecord,
  OpsRiderRecord,
  OrderResponse,
  OrderStatus,
  OrderTimelineEntry,
  RegisterPayload,
  RestaurantSummary,
  RiderOffersResponse,
  RiderProfileResponse,
  SupportAskResponse,
} from '@/types/api';

export const authApi = {
  login: async (payload: LoginPayload): Promise<AuthResponse> => {
    const { data } = await apiClient.post<AuthResponse>('/api/auth/login', payload, { timeout: 45000 });
    return data;
  },
  register: async (payload: RegisterPayload): Promise<AuthResponse> => {
    const { data } = await apiClient.post<AuthResponse>('/api/auth/register', payload, { timeout: 45000 });
    return data;
  },
};

export const restaurantsApi = {
  list: async (): Promise<RestaurantSummary[]> => {
    const { data } = await apiClient.get<RestaurantSummary[]>('/api/restaurants');
    return data;
  },
};

export const ordersApi = {
  list: async (status?: OrderStatus): Promise<OrderResponse[]> => {
    const { data } = await apiClient.get<OrderResponse[]>('/api/orders', {
      params: status ? { status } : undefined,
    });
    return data;
  },
  getById: async (id: string): Promise<OrderResponse> => {
    const { data } = await apiClient.get<OrderResponse>(`/api/orders/${id}`);
    return data;
  },
  getTimeline: async (id: string): Promise<OrderTimelineEntry[]> => {
    const { data } = await apiClient.get<OrderTimelineEntry[]>(`/api/orders/${id}/timeline`);
    return data;
  },
  create: async (payload: CreateOrderPayload, idempotencyKey: string): Promise<OrderResponse> => {
    const { data } = await apiClient.post<OrderResponse>('/api/orders', payload, {
      headers: { 'Idempotency-Key': idempotencyKey },
    });
    return data;
  },
  updateStatus: async (id: string, status: OrderStatus): Promise<OrderResponse> => {
    const { data } = await apiClient.post<OrderResponse>(`/api/orders/${id}/status`, { status });
    return data;
  },
  trackingStreamUrl: (orderId: string, token: string): string =>
    `${API_BASE_URL}/api/orders/${orderId}/track?token=${encodeURIComponent(token)}`,
};

export const riderApi = {
  getProfile: async (riderId: string): Promise<RiderProfileResponse> => {
    const { data } = await apiClient.get<RiderProfileResponse>(`/api/riders/${riderId}/profile`);
    return data;
  },
  getOffers: async (riderId: string): Promise<RiderOffersResponse> => {
    const { data } = await apiClient.get<RiderOffersResponse>(`/api/riders/${riderId}/offers`);
    return data;
  },
  acceptOffer: async (riderId: string, offerId: string): Promise<Record<string, unknown>> => {
    const { data } = await apiClient.post<Record<string, unknown>>(
      `/api/riders/${riderId}/offers/${offerId}/accept`,
      {}
    );
    return data;
  },
  rejectOffer: async (riderId: string, offerId: string): Promise<Record<string, unknown>> => {
    const { data } = await apiClient.post<Record<string, unknown>>(
      `/api/riders/${riderId}/offers/${offerId}/reject`,
      {}
    );
    return data;
  },
  sendLocation: async (
    riderId: string,
    payload: { latitude: number; longitude: number; timestamp: string }
  ): Promise<Record<string, unknown>> => {
    const { data } = await apiClient.post<Record<string, unknown>>(
      `/api/riders/${riderId}/location`,
      payload
    );
    return data;
  },
};

export const supportApi = {
  ask: async (orderId: string, question: string): Promise<SupportAskResponse> => {
    const { data } = await apiClient.post<SupportAskResponse>('/api/support/ask', {
      orderId,
      question,
    });
    return data;
  },
};

export const opsApi = {
  getOverview: async (): Promise<OpsOverviewResponse> => {
    const { data } = await apiClient.get<OpsOverviewResponse>('/api/ops/overview');
    return data;
  },
  listRiders: async (): Promise<OpsRiderRecord[]> => {
    const { data } = await apiClient.get<OpsRiderRecord[]>('/api/ops/riders');
    return data;
  },
  listOffers: async (): Promise<OpsOfferRecord[]> => {
    const { data } = await apiClient.get<OpsOfferRecord[]>('/api/ops/offers');
    return data;
  },
  listPayments: async (): Promise<OpsPaymentRecord[]> => {
    const { data } = await apiClient.get<OpsPaymentRecord[]>('/api/ops/payments');
    return data;
  },
  classifyDelay: async (orderId: string): Promise<DelayClassificationResult> => {
    const { data } = await apiClient.get<DelayClassificationResult>(`/api/ops/orders/${orderId}/delay`);
    return data;
  },
};
