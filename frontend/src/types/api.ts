export type UserRole = 'CUSTOMER' | 'RESTAURANT' | 'RIDER' | 'ADMIN';

export type OrderStatus =
  | 'PLACED'
  | 'ACCEPTED'
  | 'READY'
  | 'PICKED_UP'
  | 'DELIVERED'
  | 'CANCELLED';

export type PaymentStatus = 'PENDING' | 'SUCCESS' | 'FAILED';

export type RiderAvailabilityStatus = 'ONLINE' | 'OFFLINE' | 'BUSY';

export type OfferStatus = 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'EXPIRED' | 'CANCELLED';

export type DelayCategory =
  | 'RESTAURANT_PREPARATION_DELAY'
  | 'RIDER_UNAVAILABLE'
  | 'DISPATCH_DELAY'
  | 'RIDER_TRAVEL_DELAY'
  | 'PAYMENT_DELAY'
  | 'UNKNOWN';

export interface ApiErrorResponse {
  timestamp: string;
  status: number;
  error: string;
  message: string;
  path: string;
}

export interface AuthResponse {
  token: string;
  tokenType: string;
  expiresInSeconds: number;
  userId: string;
  actorId: string;
  email: string;
  role: UserRole;
}

export interface LoginPayload {
  email: string;
  password: string;
}

export interface RegisterPayload {
  email: string;
  password: string;
  role: UserRole;
  name: string;
  phone?: string;
  latitude?: number;
  longitude?: number;
  capacity?: number;
}

export interface RestaurantSummary {
  id: string;
  name: string;
  latitude: number;
  longitude: number;
}

export interface OrderItemDto {
  id: string;
  name: string;
  quantity: number;
  unit_price: number;
}

export interface OrderResponse {
  id: string;
  status: OrderStatus;
  total: number;
  payment_status: PaymentStatus;
  customer_id: string;
  restaurant_id: string;
  assigned_rider_id: string | null;
  pickup_latitude: number;
  pickup_longitude: number;
  delivery_latitude: number;
  delivery_longitude: number;
  items: OrderItemDto[];
  created_at: string;
  updated_at: string;
  ready_at: string | null;
  delivered_at: string | null;
}

export interface CreateOrderPayload {
  restaurant_id: string;
  items: Array<{
    name: string;
    quantity: number;
    unit_price: number;
  }>;
  delivery_latitude: number;
  delivery_longitude: number;
}

export interface OrderTimelineEntry {
  id: string;
  previous_status: OrderStatus | null;
  new_status: OrderStatus;
  changed_by: string;
  created_at: string;
}

export interface TrackingEvent {
  order_id: string;
  order_status: OrderStatus;
  rider_id: string | null;
  rider_latitude: number | null;
  rider_longitude: number | null;
  eta_seconds: number | null;
  event_timestamp: string;
}

export interface RiderOfferSummary {
  offer_id: string;
  order_id: string;
  expires_at: string;
}

export interface RiderOffersResponse {
  offers: RiderOfferSummary[];
}

export interface RiderProfileResponse {
  id: string;
  name: string;
  capacity: number;
  active_order_count: number;
  reserved_offer_count: number;
  availability_status: RiderAvailabilityStatus;
  online: boolean;
  latitude: number | null;
  longitude: number | null;
  last_location_at: string | null;
}

export interface DelayClassificationResult {
  category: DelayCategory;
  summary: string;
  evidence: Record<string, unknown>;
}

export interface SupportAskResponse {
  answer: string;
  order_id: string;
  tools_called: string[];
  delay_classification: DelayClassificationResult | null;
  order_data: Record<string, unknown>;
  grounded: boolean;
  source: 'llm' | 'deterministic_fallback' | string;
}

export interface OpsOverviewResponse {
  total_orders: number;
  orders_awaiting_dispatch: number;
  active_deliveries: number;
  delivered_orders: number;
  cancelled_orders: number;
  orders_by_status: Record<OrderStatus, number>;
  total_riders: number;
  available_riders: number;
  busy_riders: number;
  offline_riders: number;
  online_heartbeat_riders: number;
  pending_offers: number;
  accepted_offers: number;
  expired_offers: number;
  rejected_offers: number;
}

export interface OpsRiderRecord {
  id: string;
  name: string;
  capacity: number;
  active_order_count: number;
  reserved_offer_count: number;
  availability_status: RiderAvailabilityStatus;
  online: boolean;
  latitude: number | null;
  longitude: number | null;
  last_location_at: string | null;
}

export interface OpsOfferRecord {
  id: string;
  order_id: string;
  rider_id: string;
  offer_status: OfferStatus;
  expires_at: string;
  created_at: string;
  responded_at: string | null;
}

export interface OpsPaymentRecord {
  id: string;
  provider_event_id: string;
  order_id: string;
  event_type: string;
  amount: number;
  processing_status: string;
  received_at: string;
}
