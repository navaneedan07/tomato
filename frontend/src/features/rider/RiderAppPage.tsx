import React, { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Bike,
  Check,
  Clock,
  LocateFixed,
  LogOut,
  MapPin,
  Navigation,
  Package,
  Radio,
  X,
} from 'lucide-react';
import { ordersApi, riderApi } from '@/lib/api/endpoints';
import { extractErrorMessage } from '@/lib/api/client';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatCurrency, formatRelativeTime, shortId } from '@/lib/utils';
import { BrandWordmark } from '@/components/layout/AppShell';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { Badge, OrderStatusBadge, RiderStatusBadge } from '@/components/ui/Badge';
import { EmptyState, ErrorBanner, Skeleton } from '@/components/feedback/FeedbackStates';
import { useToast } from '@/components/feedback/ToastProvider';
import type { OrderStatus } from '@/types/api';

function OfferCountdown({ expiresAt }: { expiresAt: string }) {
  const [remaining, setRemaining] = useState(() =>
    Math.max(0, Math.ceil((new Date(expiresAt).getTime() - Date.now()) / 1000))
  );

  useEffect(() => {
    const id = window.setInterval(() => {
      setRemaining(Math.max(0, Math.ceil((new Date(expiresAt).getTime() - Date.now()) / 1000)));
    }, 500);
    return () => window.clearInterval(id);
  }, [expiresAt]);

  return (
    <Badge tone={remaining <= 10 ? 'red' : 'amber'}>
      <Clock className="h-3 w-3" />
      <span className="tabular-nums">{remaining > 0 ? `${remaining}s left` : 'Expired'}</span>
    </Badge>
  );
}

export function RiderAppPage() {
  const { session, logout } = useAuth();
  const riderId = session?.actorId ?? '';
  const queryClient = useQueryClient();
  const { toast } = useToast();

  const [sharingGps, setSharingGps] = useState(false);
  const [gpsError, setGpsError] = useState<string | null>(null);
  const [lastPingStatus, setLastPingStatus] = useState<string | null>(null);
  const pingIntervalRef = useRef<number | null>(null);

  const profileQuery = useQuery({
    queryKey: ['rider-profile', riderId],
    queryFn: () => riderApi.getProfile(riderId),
    enabled: Boolean(riderId),
    refetchInterval: 5000,
  });

  const offersQuery = useQuery({
    queryKey: ['rider-offers', riderId],
    queryFn: () => riderApi.getOffers(riderId),
    enabled: Boolean(riderId),
    refetchInterval: 3000,
  });

  const deliveriesQuery = useQuery({
    queryKey: ['orders', 'rider'],
    queryFn: () => ordersApi.list(),
    enabled: Boolean(riderId),
    refetchInterval: 5000,
  });

  const sendCurrentPosition = React.useCallback(() => {
    if (!navigator.geolocation) {
      setGpsError('Geolocation is not supported by this browser.');
      setSharingGps(false);
      return;
    }
    navigator.geolocation.getCurrentPosition(
      async (pos) => {
        setGpsError(null);
        try {
          await riderApi.sendLocation(riderId, {
            latitude: pos.coords.latitude,
            longitude: pos.coords.longitude,
            timestamp: new Date().toISOString(),
          });
          setLastPingStatus(
            `Pinged ${pos.coords.latitude.toFixed(4)}, ${pos.coords.longitude.toFixed(4)} at ${new Date().toLocaleTimeString()}`
          );
          queryClient.invalidateQueries({ queryKey: ['rider-profile', riderId] });
        } catch (err) {
          setGpsError(extractErrorMessage(err));
        }
      },
      (geoErr) => {
        setGpsError(
          geoErr.code === geoErr.PERMISSION_DENIED
            ? 'Location permission was denied. Enable browser location access to go online.'
            : `Location unavailable: ${geoErr.message}`
        );
        setSharingGps(false);
      },
      { enableHighAccuracy: true, timeout: 8000 }
    );
  }, [queryClient, riderId]);

  useEffect(() => {
    if (!sharingGps || !riderId) {
      if (pingIntervalRef.current) {
        window.clearInterval(pingIntervalRef.current);
        pingIntervalRef.current = null;
      }
      return;
    }

    sendCurrentPosition();
    pingIntervalRef.current = window.setInterval(sendCurrentPosition, 5000);

    return () => {
      if (pingIntervalRef.current) {
        window.clearInterval(pingIntervalRef.current);
        pingIntervalRef.current = null;
      }
    };
  }, [sharingGps, riderId, sendCurrentPosition]);

  const acceptMutation = useMutation({
    mutationFn: (offerId: string) => riderApi.acceptOffer(riderId, offerId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['rider-offers', riderId] });
      queryClient.invalidateQueries({ queryKey: ['rider-profile', riderId] });
      queryClient.invalidateQueries({ queryKey: ['orders', 'rider'] });
      toast({ variant: 'success', title: 'Offer accepted', description: 'Order assigned to you.' });
    },
    onError: (err) => {
      queryClient.invalidateQueries({ queryKey: ['rider-offers', riderId] });
      toast({ variant: 'error', title: 'Could not accept offer', description: extractErrorMessage(err) });
    },
  });

  const rejectMutation = useMutation({
    mutationFn: (offerId: string) => riderApi.rejectOffer(riderId, offerId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['rider-offers', riderId] });
      queryClient.invalidateQueries({ queryKey: ['rider-profile', riderId] });
      toast({ variant: 'info', title: 'Offer rejected', description: 'Order returned to dispatch queue.' });
    },
    onError: (err) => {
      toast({ variant: 'error', title: 'Reject failed', description: extractErrorMessage(err) });
    },
  });

  const statusMutation = useMutation({
    mutationFn: ({ orderId, status }: { orderId: string; status: OrderStatus }) =>
      ordersApi.updateStatus(orderId, status),
    onSuccess: (updated) => {
      queryClient.invalidateQueries({ queryKey: ['orders', 'rider'] });
      queryClient.invalidateQueries({ queryKey: ['rider-profile', riderId] });
      toast({ variant: 'success', title: `Delivery #${shortId(updated.id)} → ${updated.status}` });
    },
    onError: (err) => {
      toast({ variant: 'error', title: 'Status update failed', description: extractErrorMessage(err) });
    },
  });

  const profile = profileQuery.data;
  const pendingOffers = offersQuery.data?.offers ?? [];
  const activeDeliveries = (deliveriesQuery.data ?? []).filter(
    (o) => o.status === 'READY' || o.status === 'PICKED_UP'
  );

  return (
    <div className="min-h-screen bg-[#F8F8F6] pb-12">
      {/* Mobile-first Top Bar */}
      <header className="sticky top-0 z-20 flex h-14 items-center justify-between border-b border-[#E6E6E1] bg-white px-4">
        <BrandWordmark />
        <button
          type="button"
          onClick={() => {
            setSharingGps(false);
            logout();
          }}
          className="inline-flex items-center gap-1.5 rounded-lg px-2.5 py-1.5 text-xs font-medium text-[#666666] hover:bg-[#FEF2F2] hover:text-[#C92A24] cursor-pointer"
        >
          <LogOut className="h-3.5 w-3.5" /> Sign out
        </button>
      </header>

      <main className="mx-auto max-w-lg space-y-4 p-4">
        {/* Rider Status & GPS Telemetry Card */}
        <Card>
          <CardContent className="space-y-4 p-4">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2.5">
                <div className="flex h-9 w-9 items-center justify-center rounded-full bg-[#171717] text-white">
                  <Bike className="h-4 w-4" />
                </div>
                <div>
                  <p className="text-sm font-semibold text-[#171717]">{profile?.name ?? 'Rider'}</p>
                  <p className="font-mono text-[11px] text-[#777777]">#{shortId(riderId)}</p>
                </div>
              </div>
              {profile ? (
                <RiderStatusBadge status={profile.availability_status} online={profile.online} />
              ) : (
                <Skeleton className="h-6 w-16" />
              )}
            </div>

            <div className="grid grid-cols-3 gap-2 rounded-xl bg-[#F8F8F6] p-3 text-center">
              <div>
                <p className="text-[11px] text-[#777777]">Capacity</p>
                <p className="mt-0.5 text-base font-bold tabular-nums text-[#171717]">
                  {profile ? `${profile.active_order_count}/${profile.capacity}` : '—'}
                </p>
              </div>
              <div>
                <p className="text-[11px] text-[#777777]">Reserved</p>
                <p className="mt-0.5 text-base font-bold tabular-nums text-[#171717]">
                  {profile?.reserved_offer_count ?? '—'}
                </p>
              </div>
              <div>
                <p className="text-[11px] text-[#777777]">Last Ping</p>
                <p className="mt-0.5 text-xs font-semibold text-[#171717]">
                  {formatRelativeTime(profile?.last_location_at)}
                </p>
              </div>
            </div>

            <Button
              size="lg"
              variant={sharingGps ? 'outline' : 'primary'}
              className="w-full"
              onClick={() => setSharingGps((prev) => !prev)}
            >
              {sharingGps ? (
                <>
                  <Radio className="h-4 w-4 text-[#16A36A]" />
                  Sharing Live GPS (every 5s) · Tap to Stop
                </>
              ) : (
                <>
                  <LocateFixed className="h-4 w-4" />
                  Go Online &amp; Share GPS Location
                </>
              )}
            </Button>

            {lastPingStatus && (
              <p className="text-center font-mono text-[11px] text-[#16A36A]">{lastPingStatus}</p>
            )}
            {gpsError && <ErrorBanner message={gpsError} />}
          </CardContent>
        </Card>

        {/* Pending Offers */}
        <section className="space-y-2.5">
          <div className="flex items-center justify-between px-1">
            <h2 className="text-xs font-semibold tracking-wider text-[#555555] uppercase">
              Pending Offers ({pendingOffers.length})
            </h2>
          </div>

          {offersQuery.isLoading ? (
            <Skeleton className="h-28 w-full" />
          ) : pendingOffers.length === 0 ? (
            <EmptyState
              icon={<Navigation className="h-5 w-5" />}
              title="No pending offers"
              description="Keep GPS sharing active so the dispatch engine can route nearby READY orders to you."
            />
          ) : (
            pendingOffers.map((offer) => (
              <Card key={offer.offer_id} className="border-[#F04438]/40">
                <CardContent className="space-y-3 p-4">
                  <div className="flex items-center justify-between">
                    <div>
                      <p className="text-xs font-semibold text-[#171717]">
                        Order #{shortId(offer.order_id)}
                      </p>
                      <p className="font-mono text-[10px] text-[#777777]">Offer {shortId(offer.offer_id)}</p>
                    </div>
                    <OfferCountdown expiresAt={offer.expires_at} />
                  </div>

                  <div className="grid grid-cols-2 gap-2">
                    <Button
                      variant="outline"
                      size="md"
                      loading={rejectMutation.isPending}
                      onClick={() => rejectMutation.mutate(offer.offer_id)}
                    >
                      <X className="h-4 w-4" /> Reject
                    </Button>
                    <Button
                      variant="success"
                      size="md"
                      loading={acceptMutation.isPending}
                      onClick={() => acceptMutation.mutate(offer.offer_id)}
                    >
                      <Check className="h-4 w-4" /> Accept
                    </Button>
                  </div>
                </CardContent>
              </Card>
            ))
          )}
        </section>

        {/* Active Deliveries */}
        <section className="space-y-2.5">
          <h2 className="px-1 text-xs font-semibold tracking-wider text-[#555555] uppercase">
            Active Deliveries ({activeDeliveries.length})
          </h2>

          {deliveriesQuery.isLoading ? (
            <Skeleton className="h-32 w-full" />
          ) : activeDeliveries.length === 0 ? (
            <EmptyState
              icon={<Package className="h-5 w-5" />}
              title="No active deliveries"
              description="Accepted orders will appear here with pickup and drop-off details."
            />
          ) : (
            activeDeliveries.map((order) => (
              <Card key={order.id}>
                <CardHeader className="px-4 py-3">
                  <CardTitle className="font-mono">#{shortId(order.id)}</CardTitle>
                  <OrderStatusBadge status={order.status} />
                </CardHeader>
                <CardContent className="space-y-3 p-4 text-xs">
                  <div className="space-y-1.5">
                    <p className="flex items-center gap-1.5 text-[#555555]">
                      <MapPin className="h-3.5 w-3.5 text-[#171717]" />
                      Pickup: {order.pickup_latitude.toFixed(4)}, {order.pickup_longitude.toFixed(4)}
                    </p>
                    <p className="flex items-center gap-1.5 text-[#555555]">
                      <MapPin className="h-3.5 w-3.5 text-[#16A36A]" />
                      Drop-off: {order.delivery_latitude.toFixed(4)}, {order.delivery_longitude.toFixed(4)}
                    </p>
                  </div>
                  <div className="rounded-lg bg-[#F8F8F6] px-3 py-2 text-[#333333]">
                    {order.items.map((i) => `${i.quantity}x ${i.name}`).join(', ')} ·{' '}
                    <span className="font-semibold">{formatCurrency(order.total)}</span>
                  </div>

                  {order.status === 'READY' && (
                    <Button
                      size="lg"
                      className="w-full"
                      loading={statusMutation.isPending}
                      onClick={() => statusMutation.mutate({ orderId: order.id, status: 'PICKED_UP' })}
                    >
                      Confirm Pickup (PICKED_UP)
                    </Button>
                  )}
                  {order.status === 'PICKED_UP' && (
                    <Button
                      size="lg"
                      variant="success"
                      className="w-full"
                      loading={statusMutation.isPending}
                      onClick={() => statusMutation.mutate({ orderId: order.id, status: 'DELIVERED' })}
                    >
                      Complete Delivery (DELIVERED)
                    </Button>
                  )}
                </CardContent>
              </Card>
            ))
          )}
        </section>
      </main>
    </div>
  );
}
