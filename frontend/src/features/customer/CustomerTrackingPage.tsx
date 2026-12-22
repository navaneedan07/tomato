import React, { useMemo } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, Clock, MapPin, MessageSquareText, Radio, UserCheck, WifiOff } from 'lucide-react';
import { ordersApi } from '@/lib/api/endpoints';
import { extractErrorMessage } from '@/lib/api/client';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatCurrency, formatDateTime, formatEta, formatRelativeTime, shortId } from '@/lib/utils';
import { useOrderTrackingSse } from '@/features/tracking/useOrderTrackingSse';
import { TrackingMap, type MapMarkerPoint } from '@/components/maps/TrackingMap';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/Card';
import { Badge, OrderStatusBadge, PaymentStatusBadge } from '@/components/ui/Badge';
import { OrderStepper } from '@/components/ui/OrderStepper';
import { Button } from '@/components/ui/Button';
import { ErrorBanner, Skeleton } from '@/components/feedback/FeedbackStates';

export function CustomerTrackingPage() {
  const { id } = useParams<{ id: string }>();
  const { session } = useAuth();

  const orderQuery = useQuery({
    queryKey: ['order', id],
    queryFn: () => ordersApi.getById(id!),
    enabled: Boolean(id),
    refetchInterval: 15000,
  });

  const timelineQuery = useQuery({
    queryKey: ['order-timeline', id],
    queryFn: () => ordersApi.getTimeline(id!),
    enabled: Boolean(id),
    refetchInterval: 15000,
  });

  const { latestEvent, connectionState, lastHeartbeatAt } = useOrderTrackingSse(id, session?.token ?? null);

  const order = orderQuery.data;
  const effectiveStatus = latestEvent?.order_status ?? order?.status ?? 'PLACED';
  const effectiveRiderId = latestEvent?.rider_id ?? order?.assigned_rider_id ?? null;
  const riderLat = latestEvent?.rider_latitude ?? null;
  const riderLng = latestEvent?.rider_longitude ?? null;
  const etaSeconds = latestEvent?.eta_seconds ?? null;

  const markers = useMemo<MapMarkerPoint[]>(() => {
    if (!order) return [];
    const list: MapMarkerPoint[] = [
      {
        id: 'pickup',
        lat: order.pickup_latitude,
        lng: order.pickup_longitude,
        kind: 'restaurant',
        label: 'Restaurant Pickup',
      },
      {
        id: 'dropoff',
        lat: order.delivery_latitude,
        lng: order.delivery_longitude,
        kind: 'customer',
        label: 'Delivery Address',
      },
    ];
    if (riderLat !== null && riderLng !== null) {
      list.push({
        id: 'rider',
        lat: riderLat,
        lng: riderLng,
        kind: 'rider',
        label: `Rider ${shortId(effectiveRiderId)}`,
      });
    }
    return list;
  }, [order, riderLat, riderLng, effectiveRiderId]);

  if (orderQuery.isLoading) {
    return <Skeleton className="h-[520px] w-full" />;
  }

  if (orderQuery.isError || !order) {
    return <ErrorBanner message={extractErrorMessage(orderQuery.error)} onRetry={() => orderQuery.refetch()} />;
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <Link to="/customer" className="rounded-lg border border-[#E6E6E1] bg-white p-2 text-[#555555] hover:bg-[#F5F5F2]">
            <ArrowLeft className="h-4 w-4" />
          </Link>
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <h2 className="text-lg font-semibold tracking-tight text-[#171717]">
                Live Tracking · #{shortId(order.id)}
              </h2>
              <OrderStatusBadge status={effectiveStatus} />
              <PaymentStatusBadge status={order.payment_status} />
            </div>
            <p className="mt-0.5 text-xs text-[#777777]">
              Streaming directly from <code className="font-mono">GET /api/orders/{shortId(order.id)}/track</code>
            </p>
          </div>
        </div>

        <div className="flex items-center gap-2">
          {connectionState === 'connected' && (
            <Badge tone="green">
              <Radio className="h-3 w-3" /> Live SSE Connected
            </Badge>
          )}
          {(connectionState === 'connecting' || connectionState === 'reconnecting') && (
            <Badge tone="amber">
              {connectionState === 'connecting' ? 'Connecting SSE…' : 'Reconnecting SSE…'}
            </Badge>
          )}
          {connectionState === 'unavailable' && (
            <Badge tone="red">
              <WifiOff className="h-3 w-3" /> Tracking temporarily unavailable
            </Badge>
          )}
          <Link to={`/customer/support?orderId=${order.id}`}>
            <Button variant="outline" size="sm">
              <MessageSquareText className="h-3.5 w-3.5" />
              AI Support
            </Button>
          </Link>
        </div>
      </div>

      {connectionState === 'unavailable' && (
        <ErrorBanner message="Live SSE tracking stream is currently unavailable. Order details below reflect the latest fetched backend state." />
      )}

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
        {/* Map Column */}
        <div className="space-y-4 lg:col-span-8">
          <TrackingMap
            markers={markers}
            heightClass="h-[460px]"
            emptyMessage="Waiting for backend coordinates."
          />

          <Card>
            <CardContent>
              <OrderStepper status={effectiveStatus} />
            </CardContent>
          </Card>
        </div>

        {/* Telemetry Sidebar */}
        <div className="space-y-4 lg:col-span-4">
          <Card>
            <CardHeader>
              <CardTitle>Estimated Arrival</CardTitle>
              <Clock className="h-4 w-4 text-[#777777]" />
            </CardHeader>
            <CardContent>
              <p className="text-2xl font-bold tracking-tight tabular-nums text-[#171717]">
                {formatEta(etaSeconds)}
              </p>
              <p className="mt-1 text-[11px] text-[#777777]">
                {etaSeconds !== null
                  ? `Backend Haversine baseline (${etaSeconds}s remaining)`
                  : 'ETA becomes available once a rider with live GPS is assigned.'}
              </p>
            </CardContent>
          </Card>

          <Card>
            <CardHeader>
              <CardTitle>Rider Telemetry</CardTitle>
              <UserCheck className="h-4 w-4 text-[#777777]" />
            </CardHeader>
            <CardContent className="space-y-2.5 text-xs">
              <div className="flex justify-between">
                <span className="text-[#777777]">Assigned Rider</span>
                <span className="font-mono font-medium text-[#171717]">
                  {effectiveRiderId ? shortId(effectiveRiderId) : 'Unassigned'}
                </span>
              </div>
              <div className="flex justify-between">
                <span className="text-[#777777]">Live Coordinates</span>
                <span className="font-mono text-[#171717]">
                  {riderLat !== null && riderLng !== null
                    ? `${riderLat.toFixed(4)}, ${riderLng.toFixed(4)}`
                    : 'Not yet reported'}
                </span>
              </div>
              <div className="flex justify-between">
                <span className="text-[#777777]">Last Update</span>
                <span className="text-[#171717]">
                  {latestEvent?.event_timestamp
                    ? formatRelativeTime(latestEvent.event_timestamp)
                    : lastHeartbeatAt
                      ? `Heartbeat ${formatRelativeTime(lastHeartbeatAt)}`
                      : 'Waiting…'}
                </span>
              </div>
            </CardContent>
          </Card>

          <Card>
            <CardHeader>
              <CardTitle>Order Summary</CardTitle>
              <MapPin className="h-4 w-4 text-[#777777]" />
            </CardHeader>
            <CardContent className="space-y-2 text-xs">
              {order.items.map((item) => (
                <div key={item.id} className="flex justify-between">
                  <span className="text-[#333333]">
                    {item.quantity}x {item.name}
                  </span>
                  <span className="tabular-nums text-[#555555]">
                    {formatCurrency(item.unit_price * item.quantity)}
                  </span>
                </div>
              ))}
              <div className="flex justify-between border-t border-[#F0F0EC] pt-2 font-semibold text-[#171717]">
                <span>Total</span>
                <span className="tabular-nums">{formatCurrency(order.total)}</span>
              </div>
            </CardContent>
          </Card>

          <Card>
            <CardHeader>
              <CardTitle>Timeline</CardTitle>
            </CardHeader>
            <CardContent>
              <ol className="space-y-3 border-l border-[#E6E6E1] pl-3.5 text-xs">
                {(timelineQuery.data ?? []).map((ev) => (
                  <li key={ev.id} className="relative">
                    <span className="absolute -left-[19px] top-1 h-2 w-2 rounded-full bg-[#171717]" />
                    <p className="font-medium text-[#171717]">{ev.new_status}</p>
                    <p className="text-[11px] text-[#777777]">{formatDateTime(ev.created_at)}</p>
                  </li>
                ))}
              </ol>
            </CardContent>
          </Card>
        </div>
      </div>
    </div>
  );
}
