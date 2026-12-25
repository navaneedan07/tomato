import { Reliability, Decisions } from './Reliability';
import React, { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Bar,
  BarChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import {
  Bike,
  CheckCircle2,
  Clock,
  CreditCard,
  Package,
  Radio,
  Search,
  Sparkles,
  WifiOff,
} from 'lucide-react';
import { opsApi, ordersApi } from '@/lib/api/endpoints';
import { extractErrorMessage } from '@/lib/api/client';
import { formatCurrency, formatDateTime, formatRelativeTime, shortId } from '@/lib/utils';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import {
  Badge,
  OfferStatusBadge,
  OrderStatusBadge,
  PaymentStatusBadge,
  RiderStatusBadge,
} from '@/components/ui/Badge';
import { TrackingMap, type MapMarkerPoint } from '@/components/maps/TrackingMap';
import { EmptyState, ErrorBanner, Skeleton } from '@/components/feedback/FeedbackStates';
import { useToast } from '@/components/feedback/ToastProvider';
import { useAuth } from '@/lib/auth/AuthContext';
import type { DelayClassificationResult, OpsRiderRecord, OrderResponse } from '@/types/api';

/* -------------------- OVERVIEW -------------------- */

export function AdminOverviewPage() {
  const overviewQuery = useQuery({
    queryKey: ['ops', 'overview'],
    queryFn: opsApi.getOverview,
    refetchInterval: 5000,
  });

  if (overviewQuery.isError) {
    return (
      <ErrorBanner
        message={extractErrorMessage(overviewQuery.error)}
        onRetry={() => overviewQuery.refetch()}
      />
    );
  }

  const d = overviewQuery.data;

  const statusChartData = d
    ? Object.entries(d.orders_by_status).map(([status, count]) => ({ status, count }))
    : [];

  const kpis = [
    { label: 'Total Orders', value: d?.total_orders, icon: <Package className="h-4 w-4 text-[#171717]" /> },
    { label: 'Awaiting Dispatch (READY)', value: d?.orders_awaiting_dispatch, icon: <Clock className="h-4 w-4 text-[#F04438]" /> },
    { label: 'Active Deliveries', value: d?.active_deliveries, icon: <Radio className="h-4 w-4 text-[#1D4ED8]" /> },
    { label: 'Available Riders', value: d?.available_riders, icon: <Bike className="h-4 w-4 text-[#16A36A]" /> },
    { label: 'Offline Riders', value: d?.offline_riders, icon: <WifiOff className="h-4 w-4 text-[#777777]" /> },
    { label: 'Delivered Orders', value: d?.delivered_orders, icon: <CheckCircle2 className="h-4 w-4 text-[#16A36A]" /> },
  ];

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-xl font-semibold tracking-tight text-[#171717]">Operations Overview</h2>
        <p className="mt-0.5 text-xs text-[#777777]">
          Live dispatch, rider fleet, and order fulfillment telemetry directly from PostgreSQL &amp; Redis.
        </p>
      </div>

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {kpis.map((kpi) => (
          <Card key={kpi.label}>
            <CardContent className="flex items-start justify-between">
              <div>
                <p className="text-xs font-medium text-[#777777]">{kpi.label}</p>
                {overviewQuery.isLoading ? (
                  <Skeleton className="mt-2 h-8 w-16" />
                ) : (
                  <p className="mt-1.5 text-2xl font-bold tabular-nums text-[#171717]">{kpi.value ?? 0}</p>
                )}
              </div>
              <div className="rounded-lg bg-[#F8F8F6] p-2">{kpi.icon}</div>
            </CardContent>
          </Card>
        ))}
      </div>

      <Reliability />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <CardHeader>
            <CardTitle>Orders by State Machine Status</CardTitle>
            <span className="text-xs text-[#777777]">Source: /api/ops/overview</span>
          </CardHeader>
          <CardContent className="h-64">
            {overviewQuery.isLoading ? (
              <Skeleton className="h-full w-full" />
            ) : (
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={statusChartData} margin={{ top: 8, right: 12, left: -16, bottom: 0 }}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#EFEFEC" />
                  <XAxis dataKey="status" tick={{ fontSize: 11, fill: '#555555' }} />
                  <YAxis allowDecimals={false} tick={{ fontSize: 11, fill: '#555555' }} />
                  <Tooltip />
                  <Bar dataKey="count" fill="#F04438" radius={[6, 6, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            )}
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <CardTitle>Dispatch Offer Summary</CardTitle>
          </CardHeader>
          <CardContent className="space-y-3 text-xs">
            <div className="flex items-center justify-between border-b border-[#F0F0EC] pb-2.5">
              <span className="text-[#555555]">Pending Offers</span>
              <span className="font-semibold tabular-nums">{d?.pending_offers ?? 0}</span>
            </div>
            <div className="flex items-center justify-between border-b border-[#F0F0EC] pb-2.5">
              <span className="text-[#555555]">Accepted Offers</span>
              <span className="font-semibold tabular-nums text-[#16A36A]">{d?.accepted_offers ?? 0}</span>
            </div>
            <div className="flex items-center justify-between border-b border-[#F0F0EC] pb-2.5">
              <span className="text-[#555555]">Expired Offers</span>
              <span className="font-semibold tabular-nums text-[#C92A24]">{d?.expired_offers ?? 0}</span>
            </div>
            <div className="flex items-center justify-between border-b border-[#F0F0EC] pb-2.5">
              <span className="text-[#555555]">Rejected Offers</span>
              <span className="font-semibold tabular-nums">{d?.rejected_offers ?? 0}</span>
            </div>
            <div className="flex items-center justify-between pt-1">
              <span className="text-[#555555]">Live Redis Heartbeats</span>
              <Badge tone="green">{d?.online_heartbeat_riders ?? 0} online</Badge>
            </div>
          </CardContent>
        </Card>
      </div>
    </div>
  );
}

/* -------------------- LIVE DISPATCH MAP & MONITOR -------------------- */

export function AdminDispatchPage() {
  const [riderFilter, setRiderFilter] = useState<'ALL' | 'ONLINE' | 'BUSY' | 'OFFLINE'>('ALL');
  const [selectedRider, setSelectedRider] = useState<OpsRiderRecord | null>(null);

  const ridersQuery = useQuery({
    queryKey: ['ops', 'riders'],
    queryFn: opsApi.listRiders,
    refetchInterval: 5000,
  });

  const ordersQuery = useQuery({
    queryKey: ['orders', 'admin'],
    queryFn: () => ordersApi.list(),
    refetchInterval: 5000,
  });

  const offersQuery = useQuery({
    queryKey: ['ops', 'offers'],
    queryFn: opsApi.listOffers,
    refetchInterval: 4000,
  });

  const filteredRiders = useMemo(() => {
    return (ridersQuery.data ?? []).filter((r) => {
      if (riderFilter === 'ALL') return true;
      if (riderFilter === 'OFFLINE') return !r.online || r.availability_status === 'OFFLINE';
      return r.online && r.availability_status === riderFilter;
    });
  }, [ridersQuery.data, riderFilter]);

  const markers = useMemo<MapMarkerPoint[]>(() => {
    const list: MapMarkerPoint[] = [];

    for (const r of filteredRiders) {
      if (r.latitude !== null && r.longitude !== null) {
        list.push({
          id: `rider-${r.id}`,
          lat: r.latitude,
          lng: r.longitude,
          kind: !r.online ? 'rider-offline' : r.availability_status === 'BUSY' ? 'rider-busy' : 'rider',
          label: `${r.name} (${r.active_order_count}/${r.capacity})`,
          onClick: () => setSelectedRider(r),
        });
      }
    }

    for (const o of ordersQuery.data ?? []) {
      if (o.status === 'READY' || o.status === 'PICKED_UP') {
        list.push({
          id: `order-pickup-${o.id}`,
          lat: o.pickup_latitude,
          lng: o.pickup_longitude,
          kind: 'restaurant',
          label: `Pickup #${shortId(o.id)} (${o.status})`,
        });
      }
    }
    return list;
  }, [filteredRiders, ordersQuery.data]);

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="text-xl font-semibold tracking-tight text-[#171717]">Live Dispatch Map</h2>
          <p className="mt-0.5 text-xs text-[#777777]">
            Real rider coordinates from Redis GEO and active order pickups from PostgreSQL.
          </p>
        </div>
        <div className="flex items-center gap-1.5 rounded-lg border border-[#E6E6E1] bg-white p-1">
          {(['ALL', 'ONLINE', 'BUSY', 'OFFLINE'] as const).map((f) => (
            <button
              key={f}
              type="button"
              onClick={() => setRiderFilter(f)}
              className={`rounded-md px-3 py-1 text-xs font-medium cursor-pointer ${
                riderFilter === f
                  ? 'bg-[#171717] text-white'
                  : 'text-[#555555] hover:bg-[#F5F5F2]'
              }`}
            >
              {f}
            </button>
          ))}
        </div>
      </div>

      <Decisions />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
        <div className="lg:col-span-8">
          <TrackingMap
            markers={markers}
            heightClass="h-[460px]"
            emptyMessage="No riders with live coordinates match this filter."
          />
        </div>

        <Card className="lg:col-span-4">
          <CardHeader>
            <CardTitle>Selected Rider</CardTitle>
            <span className="text-xs text-[#777777]">{filteredRiders.length} shown</span>
          </CardHeader>
          <CardContent>
            {selectedRider ? (
              <div className="space-y-3 text-xs">
                <div className="flex items-center justify-between">
                  <span className="text-sm font-semibold text-[#171717]">{selectedRider.name}</span>
                  <RiderStatusBadge status={selectedRider.availability_status} online={selectedRider.online} />
                </div>
                <p className="font-mono text-[11px] text-[#777777]">{selectedRider.id}</p>
                <div className="space-y-2 border-t border-[#F0F0EC] pt-3">
                  <div className="flex justify-between">
                    <span className="text-[#777777]">Active / Capacity</span>
                    <span className="font-semibold tabular-nums">
                      {selectedRider.active_order_count} / {selectedRider.capacity}
                    </span>
                  </div>
                  <div className="flex justify-between">
                    <span className="text-[#777777]">Reserved Offers</span>
                    <span className="font-semibold tabular-nums">{selectedRider.reserved_offer_count}</span>
                  </div>
                  <div className="flex justify-between">
                    <span className="text-[#777777]">Coordinates</span>
                    <span className="font-mono">
                      {selectedRider.latitude !== null && selectedRider.longitude !== null
                        ? `${selectedRider.latitude.toFixed(4)}, ${selectedRider.longitude.toFixed(4)}`
                        : 'Unavailable'}
                    </span>
                  </div>
                  <div className="flex justify-between">
                    <span className="text-[#777777]">Last Ping</span>
                    <span>{formatRelativeTime(selectedRider.last_location_at)}</span>
                  </div>
                </div>
              </div>
            ) : (
              <p className="text-xs text-[#777777]">
                Click any rider marker on the map to inspect their live capacity, reservations, and coordinates.
              </p>
            )}
          </CardContent>
        </Card>
      </div>

      {/* Dispatch Monitor Table */}
      <Card>
        <CardHeader>
          <CardTitle>Dispatch Offer Monitor</CardTitle>
          <span className="text-xs text-[#777777]">{(offersQuery.data ?? []).length} recent offers</span>
        </CardHeader>
        <CardContent className="p-0">
          {offersQuery.isLoading ? (
            <div className="p-5"><Skeleton className="h-32 w-full" /></div>
          ) : (offersQuery.data ?? []).length === 0 ? (
            <div className="p-6">
              <EmptyState title="No dispatch offers yet" description="Offers created by the RabbitMQ worker appear here." />
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-[#F0F0EC] bg-[#FAFAF8] text-[11px] text-[#777777] uppercase">
                  <tr>
                    <th className="px-4 py-3">Offer</th>
                    <th className="px-4 py-3">Order</th>
                    <th className="px-4 py-3">Rider</th>
                    <th className="px-4 py-3">Status</th>
                    <th className="px-4 py-3">Expires At</th>
                    <th className="px-4 py-3">Responded</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#F0F0EC]">
                  {(offersQuery.data ?? []).map((o) => (
                    <tr key={o.id} className="hover:bg-[#FAFAF8]">
                      <td className="px-4 py-3 font-mono">{shortId(o.id)}</td>
                      <td className="px-4 py-3 font-mono font-medium">#{shortId(o.order_id)}</td>
                      <td className="px-4 py-3 font-mono">{shortId(o.rider_id)}</td>
                      <td className="px-4 py-3"><OfferStatusBadge status={o.offer_status} /></td>
                      <td className="px-4 py-3 text-[#555555]">{formatDateTime(o.expires_at)}</td>
                      <td className="px-4 py-3 text-[#777777]">{formatDateTime(o.responded_at)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </CardContent>
      </Card>
    </div>
  );
}

/* -------------------- ORDERS MANAGEMENT -------------------- */

export function AdminOrdersPage() {
  const queryClient = useQueryClient();
  const { toast } = useToast();
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [selectedOrder, setSelectedOrder] = useState<OrderResponse | null>(null);

  const ordersQuery = useQuery({
    queryKey: ['orders', 'admin'],
    queryFn: () => ordersApi.list(),
    refetchInterval: 8000,
  });

  const cancelMutation = useMutation({
    mutationFn: (orderId: string) => ordersApi.updateStatus(orderId, 'CANCELLED'),
    onSuccess: (updated) => {
      queryClient.invalidateQueries({ queryKey: ['orders'] });
      setSelectedOrder(updated);
      toast({ variant: 'success', title: `Order #${shortId(updated.id)} cancelled by admin` });
    },
    onError: (err) => toast({ variant: 'error', title: 'Cancel failed', description: extractErrorMessage(err) }),
  });

  const filtered = useMemo(() => {
    return (ordersQuery.data ?? []).filter((o) => {
      if (statusFilter !== 'ALL' && o.status !== statusFilter) return false;
      if (!search.trim()) return true;
      const q = search.toLowerCase();
      return (
        o.id.toLowerCase().includes(q) ||
        o.customer_id.toLowerCase().includes(q) ||
        o.restaurant_id.toLowerCase().includes(q)
      );
    });
  }, [ordersQuery.data, search, statusFilter]);

  return (
    <div className="space-y-4">
      <h2 className="text-xl font-semibold tracking-tight text-[#171717]">All Orders</h2>

      <Card>
        <CardHeader className="flex-wrap">
          <div className="relative flex-1 min-w-[220px]">
            <Search className="pointer-events-none absolute left-3 top-2.5 h-3.5 w-3.5 text-[#888888]" />
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Search order, customer, or restaurant UUID…"
              className="w-full rounded-lg border border-[#DCDCD5] py-1.5 pr-3 pl-8 text-xs focus:border-[#F04438] focus:outline-none"
            />
          </div>
          <select
            aria-label="Filter orders by status"
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value)}
            className="rounded-lg border border-[#DCDCD5] bg-white px-2.5 py-1.5 text-xs"
          >
            <option value="ALL">All statuses</option>
            <option value="PLACED">PLACED</option>
            <option value="ACCEPTED">ACCEPTED</option>
            <option value="READY">READY</option>
            <option value="PICKED_UP">PICKED_UP</option>
            <option value="DELIVERED">DELIVERED</option>
            <option value="CANCELLED">CANCELLED</option>
          </select>
        </CardHeader>
        <CardContent className="p-0">
          {ordersQuery.isLoading ? (
            <div className="p-5"><Skeleton className="h-40 w-full" /></div>
          ) : filtered.length === 0 ? (
            <div className="p-6"><EmptyState title="No orders found" description="Try adjusting your search or filter." /></div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-[#F0F0EC] bg-[#FAFAF8] text-[11px] text-[#777777] uppercase">
                  <tr>
                    <th className="px-4 py-3">Order</th>
                    <th className="px-4 py-3">Customer</th>
                    <th className="px-4 py-3">Restaurant</th>
                    <th className="px-4 py-3">Rider</th>
                    <th className="px-4 py-3">Status</th>
                    <th className="px-4 py-3">Payment</th>
                    <th className="px-4 py-3">Total</th>
                    <th className="px-4 py-3">Created</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#F0F0EC]">
                  {filtered.map((o) => (
                    <tr
                      key={o.id}
                      onClick={() => setSelectedOrder(o)}
                      className="cursor-pointer hover:bg-[#FAFAF8]"
                    >
                      <td className="px-4 py-3 font-mono font-medium">#{shortId(o.id)}</td>
                      <td className="px-4 py-3 font-mono text-[#555555]">{shortId(o.customer_id)}</td>
                      <td className="px-4 py-3 font-mono text-[#555555]">{shortId(o.restaurant_id)}</td>
                      <td className="px-4 py-3 font-mono text-[#555555]">{shortId(o.assigned_rider_id)}</td>
                      <td className="px-4 py-3"><OrderStatusBadge status={o.status} /></td>
                      <td className="px-4 py-3"><PaymentStatusBadge status={o.payment_status} /></td>
                      <td className="px-4 py-3 tabular-nums font-medium">{formatCurrency(o.total)}</td>
                      <td className="px-4 py-3 text-[#777777]">{formatDateTime(o.created_at)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </CardContent>
      </Card>

      {selectedOrder && (
        <Card>
          <CardHeader>
            <CardTitle>Order Detail · #{shortId(selectedOrder.id)}</CardTitle>
            <div className="flex items-center gap-2">
              {selectedOrder.status !== 'DELIVERED' && selectedOrder.status !== 'CANCELLED' && (
                <Button
                  size="sm"
                  variant="danger"
                  loading={cancelMutation.isPending}
                  onClick={() => cancelMutation.mutate(selectedOrder.id)}
                >
                  Admin Cancel
                </Button>
              )}
              <Button size="sm" variant="outline" onClick={() => setSelectedOrder(null)}>
                Close
              </Button>
            </div>
          </CardHeader>
          <CardContent className="grid grid-cols-1 gap-4 text-xs sm:grid-cols-3">
            <div>
              <p className="text-[#777777]">Full Order ID</p>
              <p className="mt-0.5 font-mono">{selectedOrder.id}</p>
            </div>
            <div>
              <p className="text-[#777777]">Items</p>
              <p className="mt-0.5">{selectedOrder.items.map((i) => `${i.quantity}x ${i.name}`).join(', ')}</p>
            </div>
            <div>
              <p className="text-[#777777]">Pickup → Delivery</p>
              <p className="mt-0.5 font-mono">
                ({selectedOrder.pickup_latitude.toFixed(3)}, {selectedOrder.pickup_longitude.toFixed(3)}) → (
                {selectedOrder.delivery_latitude.toFixed(3)}, {selectedOrder.delivery_longitude.toFixed(3)})
              </p>
            </div>
          </CardContent>
        </Card>
      )}
    </div>
  );
}

/* -------------------- RIDERS MANAGEMENT -------------------- */

export function AdminRidersPage() {
  const ridersQuery = useQuery({
    queryKey: ['ops', 'riders'],
    queryFn: opsApi.listRiders,
    refetchInterval: 5000,
  });

  return (
    <div className="space-y-4">
      <h2 className="text-xl font-semibold tracking-tight text-[#171717]">Rider Fleet</h2>
      <Card>
        <CardContent className="p-0">
          {ridersQuery.isLoading ? (
            <div className="p-5"><Skeleton className="h-40 w-full" /></div>
          ) : (ridersQuery.data ?? []).length === 0 ? (
            <div className="p-6"><EmptyState title="No riders registered" description="Riders appear here after registration or actor seeding." /></div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-[#F0F0EC] bg-[#FAFAF8] text-[11px] text-[#777777] uppercase">
                  <tr>
                    <th className="px-4 py-3">Rider</th>
                    <th className="px-4 py-3">Status</th>
                    <th className="px-4 py-3">Capacity</th>
                    <th className="px-4 py-3">Reserved</th>
                    <th className="px-4 py-3">Live Coordinates</th>
                    <th className="px-4 py-3">Last Ping</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#F0F0EC]">
                  {(ridersQuery.data ?? []).map((r) => (
                    <tr key={r.id} className="hover:bg-[#FAFAF8]">
                      <td className="px-4 py-3">
                        <p className="font-medium text-[#171717]">{r.name}</p>
                        <p className="font-mono text-[10px] text-[#888888]">{shortId(r.id)}</p>
                      </td>
                      <td className="px-4 py-3">
                        <RiderStatusBadge status={r.availability_status} online={r.online} />
                      </td>
                      <td className="px-4 py-3 tabular-nums font-medium">
                        {r.active_order_count} / {r.capacity}
                      </td>
                      <td className="px-4 py-3 tabular-nums">{r.reserved_offer_count}</td>
                      <td className="px-4 py-3 font-mono text-[#555555]">
                        {r.latitude !== null && r.longitude !== null
                          ? `${r.latitude.toFixed(4)}, ${r.longitude.toFixed(4)}`
                          : '—'}
                      </td>
                      <td className="px-4 py-3 text-[#777777]">{formatRelativeTime(r.last_location_at)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </CardContent>
      </Card>
    </div>
  );
}

/* -------------------- PAYMENTS -------------------- */

export function AdminPaymentsPage() {
  const paymentsQuery = useQuery({
    queryKey: ['ops', 'payments'],
    queryFn: opsApi.listPayments,
    refetchInterval: 10000,
  });

  return (
    <div className="space-y-4">
      <h2 className="text-xl font-semibold tracking-tight text-[#171717]">Verified Payment Events</h2>
      <Card>
        <CardHeader>
          <CardTitle>HMAC-Verified Webhook Ledger</CardTitle>
          <CreditCard className="h-4 w-4 text-[#777777]" />
        </CardHeader>
        <CardContent className="p-0">
          {paymentsQuery.isLoading ? (
            <div className="p-5"><Skeleton className="h-40 w-full" /></div>
          ) : (paymentsQuery.data ?? []).length === 0 ? (
            <div className="p-6">
              <EmptyState
                title="No verified payment events recorded"
                description="Signed webhooks accepted by POST /api/payments/webhook appear here."
              />
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-[#F0F0EC] bg-[#FAFAF8] text-[11px] text-[#777777] uppercase">
                  <tr>
                    <th className="px-4 py-3">Provider Event ID</th>
                    <th className="px-4 py-3">Order</th>
                    <th className="px-4 py-3">Event Type</th>
                    <th className="px-4 py-3">Amount</th>
                    <th className="px-4 py-3">Processing</th>
                    <th className="px-4 py-3">Received</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#F0F0EC]">
                  {(paymentsQuery.data ?? []).map((p) => (
                    <tr key={p.id}>
                      <td className="px-4 py-3 font-mono">{p.provider_event_id}</td>
                      <td className="px-4 py-3 font-mono">#{shortId(p.order_id)}</td>
                      <td className="px-4 py-3">{p.event_type}</td>
                      <td className="px-4 py-3 tabular-nums font-medium">{formatCurrency(p.amount)}</td>
                      <td className="px-4 py-3"><Badge tone="green">{p.processing_status}</Badge></td>
                      <td className="px-4 py-3 text-[#777777]">{formatDateTime(p.received_at)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </CardContent>
      </Card>
    </div>
  );
}

/* -------------------- DELIVERY ANALYTICS -------------------- */

export function AdminAnalyticsPage() {
  const overviewQuery = useQuery({
    queryKey: ['ops', 'overview'],
    queryFn: opsApi.getOverview,
  });

  const d = overviewQuery.data;
  const offerData = d
    ? [
        { name: 'Accepted', count: d.accepted_offers },
        { name: 'Pending', count: d.pending_offers },
        { name: 'Expired', count: d.expired_offers },
        { name: 'Rejected', count: d.rejected_offers },
      ]
    : [];

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-xl font-semibold tracking-tight text-[#171717]">Delivery Analytics</h2>
        <p className="mt-0.5 text-xs text-[#777777]">Real dispatch offer outcomes and fulfillment counts.</p>
      </div>

      <Card>
        <CardHeader><CardTitle>Dispatch Offer Outcomes</CardTitle></CardHeader>
        <CardContent className="h-72">
          {overviewQuery.isLoading ? (
            <Skeleton className="h-full w-full" />
          ) : (
            <ResponsiveContainer width="100%" height="100%">
              <BarChart data={offerData} margin={{ top: 10, right: 16, left: -12, bottom: 0 }}>
                <CartesianGrid strokeDasharray="3 3" stroke="#EFEFEC" />
                <XAxis dataKey="name" tick={{ fontSize: 12, fill: '#555555' }} />
                <YAxis allowDecimals={false} tick={{ fontSize: 12, fill: '#555555' }} />
                <Tooltip />
                <Bar dataKey="count" fill="#171717" radius={[6, 6, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          )}
        </CardContent>
      </Card>
    </div>
  );
}

/* -------------------- AI OPERATIONS (DELAY CLASSIFICATION) -------------------- */

export function AdminAiOpsPage() {
  const ordersQuery = useQuery({
    queryKey: ['orders', 'admin'],
    queryFn: () => ordersApi.list(),
  });

  const [selectedOrderId, setSelectedOrderId] = useState('');
  const [result, setResult] = useState<DelayClassificationResult | null>(null);

  const classifyMutation = useMutation({
    mutationFn: (orderId: string) => opsApi.classifyDelay(orderId),
    onSuccess: (data) => setResult(data),
  });

  const targetId = selectedOrderId || ordersQuery.data?.[0]?.id || '';

  return (
    <div className="max-w-3xl space-y-6">
      <div>
        <h2 className="text-xl font-semibold tracking-tight text-[#171717]">AI &amp; Delay Operations</h2>
        <p className="mt-0.5 text-xs text-[#777777]">
          Inspect real order delay classifications from <code className="font-mono">GET /api/ops/orders/:id/delay</code>.
        </p>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>Run Delay Classification</CardTitle>
          <Sparkles className="h-4 w-4 text-[#F04438]" />
        </CardHeader>
        <CardContent className="flex flex-wrap gap-3">
          <select
            aria-label="Select order to classify"
            value={targetId}
            onChange={(e) => setSelectedOrderId(e.target.value)}
            className="flex-1 rounded-lg border border-[#DCDCD5] bg-white px-3 py-2 text-xs"
          >
            {(ordersQuery.data ?? []).map((o) => (
              <option key={o.id} value={o.id}>
                Order #{shortId(o.id)} — {o.status} ({formatDateTime(o.created_at)})
              </option>
            ))}
          </select>
          <Button
            disabled={!targetId}
            loading={classifyMutation.isPending}
            onClick={() => classifyMutation.mutate(targetId)}
          >
            Classify Delay
          </Button>
        </CardContent>
      </Card>

      {classifyMutation.isError && (
        <ErrorBanner message={extractErrorMessage(classifyMutation.error)} />
      )}

      {result && (
        <Card>
          <CardHeader>
            <CardTitle>Classification Result</CardTitle>
            <Badge tone={result.category === 'UNKNOWN' ? 'neutral' : 'red'}>{result.category}</Badge>
          </CardHeader>
          <CardContent className="space-y-4">
            <p className="text-sm text-[#171717]">{result.summary}</p>
            <div>
              <p className="mb-1.5 text-[11px] font-semibold tracking-wider text-[#777777] uppercase">
                Supporting Backend Evidence
              </p>
              <pre className="overflow-x-auto rounded-lg bg-[#171717] p-3.5 font-mono text-xs text-[#F8F8F6]">
                {JSON.stringify(result.evidence, null, 2)}
              </pre>
            </div>
          </CardContent>
        </Card>
      )}
    </div>
  );
}

/* -------------------- SETTINGS -------------------- */

export function AdminSettingsPage() {
  const { session } = useAuth();
  return (
    <div className="max-w-xl space-y-4">
      <h2 className="text-xl font-semibold tracking-tight text-[#171717]">Operations Settings</h2>
      <Card>
        <CardHeader><CardTitle>Authenticated Admin Session</CardTitle></CardHeader>
        <CardContent className="space-y-3 text-xs">
          <div className="flex justify-between">
            <span className="text-[#777777]">User ID</span>
            <span className="font-mono">{session?.userId}</span>
          </div>
          <div className="flex justify-between">
            <span className="text-[#777777]">Email</span>
            <span>{session?.email}</span>
          </div>
          <div className="flex justify-between">
            <span className="text-[#777777]">Role</span>
            <Badge tone="ink">{session?.role}</Badge>
          </div>
        </CardContent>
      </Card>
    </div>
  );
}
