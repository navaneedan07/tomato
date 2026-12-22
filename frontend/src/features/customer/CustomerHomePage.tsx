import React, { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Plus, Radio, ShoppingBag, ArrowRight, X, Trash2 } from 'lucide-react';
import { ordersApi, restaurantsApi } from '@/lib/api/endpoints';
import { extractErrorMessage } from '@/lib/api/client';
import { formatCurrency, formatDateTime, shortId } from '@/lib/utils';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { OrderStatusBadge, PaymentStatusBadge } from '@/components/ui/Badge';
import { OrderStepper } from '@/components/ui/OrderStepper';
import { EmptyState, ErrorBanner, Skeleton } from '@/components/feedback/FeedbackStates';
import { useToast } from '@/components/feedback/ToastProvider';

interface DraftItem {
  name: string;
  quantity: number;
  unit_price: number;
}

export function CustomerHomePage() {
  const queryClient = useQueryClient();
  const { toast } = useToast();
  const [createOpen, setCreateOpen] = useState(false);

  const ordersQuery = useQuery({
    queryKey: ['orders', 'customer'],
    queryFn: () => ordersApi.list(),
    refetchInterval: 10000,
  });

  const restaurantsQuery = useQuery({
    queryKey: ['restaurants'],
    queryFn: restaurantsApi.list,
    // Keep synthetic kitchens available for evaluation, after customer-facing restaurants.
    select: (rows) => [...rows].sort((a, b) =>
      Number(a.name.startsWith('Eval Restaurant ')) - Number(b.name.startsWith('Eval Restaurant '))),

  });

  const restaurantMap = useMemo(() => {
    const map = new Map<string, string>();
    for (const r of restaurantsQuery.data ?? []) {
      map.set(r.id, r.name);
    }
    return map;
  }, [restaurantsQuery.data]);

  const activeOrder = useMemo(
    () => (ordersQuery.data ?? []).find((o) => o.status !== 'DELIVERED' && o.status !== 'CANCELLED'),
    [ordersQuery.data]
  );

  // Order creation modal state
  const [restaurantId, setRestaurantId] = useState('');
  const [deliveryLat, setDeliveryLat] = useState('13.0900');
  const [deliveryLng, setDeliveryLng] = useState('80.2800');
  const [items, setItems] = useState<DraftItem[]>([{ name: 'Masala Dosa', quantity: 2, unit_price: 125 }]);
  const [formError, setFormError] = useState<string | null>(null);

  const createMutation = useMutation({
    mutationFn: async () => {
      const targetRestaurant = restaurantId || restaurantsQuery.data?.[0]?.id;
      if (!targetRestaurant) throw new Error('Please select a restaurant');
      const lat = Number(deliveryLat);
      const lng = Number(deliveryLng);
      if (Number.isNaN(lat) || lat < -90 || lat > 90 || Number.isNaN(lng) || lng < -180 || lng > 180) {
        throw new Error('Enter valid delivery latitude and longitude');
      }
      const validItems = items.filter((i) => i.name.trim() && i.quantity > 0 && i.unit_price >= 0);
      if (validItems.length === 0) throw new Error('Add at least one valid item');
      const idempotencyKey = `web-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
      return ordersApi.create(
        {
          restaurant_id: targetRestaurant,
          items: validItems,
          delivery_latitude: lat,
          delivery_longitude: lng,
        },
        idempotencyKey
      );
    },
    onSuccess: (created) => {
      queryClient.invalidateQueries({ queryKey: ['orders'] });
      toast({
        variant: 'success',
        title: `Order #${shortId(created.id)} placed`,
        description: `Total ${formatCurrency(created.total)} · Awaiting payment verification.`,
      });
      setCreateOpen(false);
      setFormError(null);
    },
    onError: (err) => {
      setFormError(extractErrorMessage(err));
    },
  });

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h2 className="text-xl font-semibold tracking-tight text-[#171717]">Your Deliveries</h2>
          <p className="mt-0.5 text-xs text-[#777777]">
            Track active orders in real time or place a new idempotent order.
          </p>
        </div>
        <Button onClick={() => setCreateOpen(true)}>
          <Plus className="h-4 w-4" />
          New Order
        </Button>
      </div>

      {ordersQuery.isError && (
        <ErrorBanner message={extractErrorMessage(ordersQuery.error)} onRetry={() => ordersQuery.refetch()} />
      )}

      {/* Active Order Spotlight */}
      {ordersQuery.isLoading ? (
        <Skeleton className="h-44 w-full" />
      ) : activeOrder ? (
        <Card className="border-[#F04438]/25">
          <CardHeader>
            <div className="flex flex-wrap items-center gap-2.5">
              <span className="inline-flex h-2 w-2 rounded-full bg-[#F04438]" />
              <CardTitle>Active Order #{shortId(activeOrder.id)}</CardTitle>
              <OrderStatusBadge status={activeOrder.status} />
              <PaymentStatusBadge status={activeOrder.payment_status} />
            </div>
            <div className="flex items-center gap-2">
              <Link to={`/customer/orders/${activeOrder.id}`}>
                <Button variant="outline" size="sm">
                  Details
                </Button>
              </Link>
              <Link to={`/customer/orders/${activeOrder.id}/track`}>
                <Button size="sm">
                  <Radio className="h-3.5 w-3.5" />
                  Track Live
                </Button>
              </Link>
            </div>
          </CardHeader>
          <CardContent className="space-y-5">
            <OrderStepper status={activeOrder.status} />
            <div className="grid grid-cols-1 gap-4 border-t border-[#F0F0EC] pt-4 text-xs sm:grid-cols-3">
              <div>
                <p className="text-[#777777]">Restaurant</p>
                <p className="mt-0.5 font-medium text-[#171717]">
                  {restaurantMap.get(activeOrder.restaurant_id) ?? shortId(activeOrder.restaurant_id)}
                </p>
              </div>
              <div>
                <p className="text-[#777777]">Delivery coordinates</p>
                <p className="mt-0.5 font-mono text-[#171717]">
                  {activeOrder.delivery_latitude.toFixed(4)}, {activeOrder.delivery_longitude.toFixed(4)}
                </p>
              </div>
              <div>
                <p className="text-[#777777]">Total</p>
                <p className="mt-0.5 text-sm font-semibold tabular-nums text-[#171717]">
                  {formatCurrency(activeOrder.total)}
                </p>
              </div>
            </div>
          </CardContent>
        </Card>
      ) : null}

      {/* Order History */}
      <Card>
        <CardHeader>
          <CardTitle>Order History</CardTitle>
          <span className="text-xs text-[#777777] tabular-nums">
            {(ordersQuery.data ?? []).length} order(s)
          </span>
        </CardHeader>
        <CardContent className="p-0">
          {ordersQuery.isLoading ? (
            <div className="space-y-2 p-5">
              <Skeleton className="h-12 w-full" />
              <Skeleton className="h-12 w-full" />
            </div>
          ) : (ordersQuery.data ?? []).length === 0 ? (
            <div className="p-6">
              <EmptyState
                icon={<ShoppingBag className="h-5 w-5" />}
                title="No orders yet"
                description="Place your first order to watch live dispatch, rider assignment, and SSE tracking."
                action={
                  <Button size="sm" onClick={() => setCreateOpen(true)}>
                    Place an order
                  </Button>
                }
              />
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-[#F0F0EC] bg-[#FAFAF8] text-[11px] font-medium text-[#777777] uppercase">
                  <tr>
                    <th className="px-5 py-3">Order</th>
                    <th className="px-5 py-3">Restaurant</th>
                    <th className="px-5 py-3">Status</th>
                    <th className="px-5 py-3">Payment</th>
                    <th className="px-5 py-3">Total</th>
                    <th className="px-5 py-3">Created</th>
                    <th className="px-5 py-3 text-right">Actions</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#F0F0EC]">
                  {(ordersQuery.data ?? []).map((order) => (
                    <tr key={order.id} className="hover:bg-[#FAFAF8]">
                      <td className="px-5 py-3.5 font-mono font-medium text-[#171717]">
                        #{shortId(order.id)}
                      </td>
                      <td className="px-5 py-3.5 text-[#333333]">
                        {restaurantMap.get(order.restaurant_id) ?? shortId(order.restaurant_id)}
                      </td>
                      <td className="px-5 py-3.5">
                        <OrderStatusBadge status={order.status} />
                      </td>
                      <td className="px-5 py-3.5">
                        <PaymentStatusBadge status={order.payment_status} />
                      </td>
                      <td className="px-5 py-3.5 font-medium tabular-nums text-[#171717]">
                        {formatCurrency(order.total)}
                      </td>
                      <td className="px-5 py-3.5 text-[#777777]">{formatDateTime(order.created_at)}</td>
                      <td className="px-5 py-3.5 text-right">
                        <div className="inline-flex items-center gap-2">
                          <Link
                            to={`/customer/orders/${order.id}/track`}
                            className="font-medium text-[#F04438] hover:text-[#C92A24]"
                          >
                            Track
                          </Link>
                          <Link
                            to={`/customer/orders/${order.id}`}
                            className="inline-flex items-center gap-0.5 font-medium text-[#171717] hover:underline"
                          >
                            Details <ArrowRight className="h-3 w-3" />
                          </Link>
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </CardContent>
      </Card>

      {/* Place Order Modal */}
      {createOpen && (
        <div
          role="dialog"
          aria-modal="true"
          aria-labelledby="new-order-title"
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4"
        >
          <div className="w-full max-w-lg rounded-2xl border border-[#E6E6E1] bg-white p-6 shadow-xl">
            <div className="flex items-center justify-between">
              <h3 id="new-order-title" className="text-base font-semibold text-[#171717]">
                Place a New Order
              </h3>
              <button
                type="button"
                onClick={() => setCreateOpen(false)}
                aria-label="Close modal"
                className="rounded-md p-1 text-[#777777] hover:bg-[#F5F5F2] cursor-pointer"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            {formError && <div className="mt-3"><ErrorBanner message={formError} /></div>}

            <div className="mt-4 space-y-4">
              <div>
                <label className="block text-xs font-medium text-[#171717]">Restaurant</label>
                {(restaurantsQuery.data ?? []).length === 0 ? (
                  <p className="mt-1 text-xs text-[#B45309]">
                    No restaurants registered yet. Register a Restaurant account first or seed via /api/eval/actors.
                  </p>
                ) : (
                  <select
                    value={restaurantId || restaurantsQuery.data?.[0]?.id || ''}
                    onChange={(e) => setRestaurantId(e.target.value)}
                    className="mt-1.5 w-full rounded-lg border border-[#DCDCD5] px-3 py-2 text-sm"
                  >
                    {(restaurantsQuery.data ?? []).map((r) => (
                      <option key={r.id} value={r.id}>
                        {r.name} ({r.latitude.toFixed(3)}, {r.longitude.toFixed(3)})
                      </option>
                    ))}
                  </select>
                )}
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-medium text-[#171717]">Delivery Latitude</label>
                  <input
                    type="text"
                    value={deliveryLat}
                    onChange={(e) => setDeliveryLat(e.target.value)}
                    className="mt-1.5 w-full rounded-lg border border-[#DCDCD5] px-3 py-2 text-sm font-mono"
                  />
                </div>
                <div>
                  <label className="block text-xs font-medium text-[#171717]">Delivery Longitude</label>
                  <input
                    type="text"
                    value={deliveryLng}
                    onChange={(e) => setDeliveryLng(e.target.value)}
                    className="mt-1.5 w-full rounded-lg border border-[#DCDCD5] px-3 py-2 text-sm font-mono"
                  />
                </div>
              </div>

              <div>
                <div className="flex items-center justify-between">
                  <label className="text-xs font-medium text-[#171717]">Items (total computed by server)</label>
                  <button
                    type="button"
                    onClick={() => setItems((prev) => [...prev, { name: '', quantity: 1, unit_price: 100 }])}
                    className="text-xs font-medium text-[#F04438] hover:underline cursor-pointer"
                  >
                    + Add item
                  </button>
                </div>
                <div className="mt-2 space-y-2">
                  {items.map((item, idx) => (
                    <div key={idx} className="grid grid-cols-12 gap-2">
                      <input
                        placeholder="Item name"
                        value={item.name}
                        onChange={(e) =>
                          setItems((prev) => prev.map((it, i) => (i === idx ? { ...it, name: e.target.value } : it)))
                        }
                        className="col-span-6 rounded-lg border border-[#DCDCD5] px-2.5 py-1.5 text-xs"
                      />
                      <input
                        type="number"
                        min={1}
                        value={item.quantity}
                        onChange={(e) =>
                          setItems((prev) =>
                            prev.map((it, i) => (i === idx ? { ...it, quantity: Number(e.target.value) } : it))
                          )
                        }
                        className="col-span-2 rounded-lg border border-[#DCDCD5] px-2 py-1.5 text-xs"
                      />
                      <input
                        type="number"
                        min={0}
                        step="0.01"
                        value={item.unit_price}
                        onChange={(e) =>
                          setItems((prev) =>
                            prev.map((it, i) => (i === idx ? { ...it, unit_price: Number(e.target.value) } : it))
                          )
                        }
                        className="col-span-3 rounded-lg border border-[#DCDCD5] px-2 py-1.5 text-xs"
                      />
                      <button
                        type="button"
                        disabled={items.length === 1}
                        onClick={() => setItems((prev) => prev.filter((_, i) => i !== idx))}
                        aria-label="Remove item"
                        className="col-span-1 flex items-center justify-center text-[#888888] hover:text-[#DC3545] disabled:opacity-30 cursor-pointer"
                      >
                        <Trash2 className="h-3.5 w-3.5" />
                      </button>
                    </div>
                  ))}
                </div>
              </div>
            </div>

            <div className="mt-6 flex justify-end gap-2">
              <Button variant="outline" onClick={() => setCreateOpen(false)}>
                Cancel
              </Button>
              <Button
                loading={createMutation.isPending}
                disabled={(restaurantsQuery.data ?? []).length === 0}
                onClick={() => createMutation.mutate()}
              >
                Place order
              </Button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
