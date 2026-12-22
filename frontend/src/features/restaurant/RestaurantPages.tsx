import React, { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { CheckCircle2, ChefHat, Clock, PackageCheck, Search } from 'lucide-react';
import { ordersApi } from '@/lib/api/endpoints';
import { extractErrorMessage } from '@/lib/api/client';
import { formatCurrency, formatDateTime, shortId } from '@/lib/utils';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { OrderStatusBadge, PaymentStatusBadge } from '@/components/ui/Badge';
import { EmptyState, ErrorBanner, Skeleton } from '@/components/feedback/FeedbackStates';
import { ConfirmDialog } from '@/components/feedback/ConfirmDialog';
import { useToast } from '@/components/feedback/ToastProvider';
import { useAuth } from '@/lib/auth/AuthContext';
import type { OrderResponse, OrderStatus } from '@/types/api';

function useRestaurantOrders() {
  return useQuery({
    queryKey: ['orders', 'restaurant'],
    queryFn: () => ordersApi.list(),
    refetchInterval: 5000,
  });
}

function useOrderTransition() {
  const queryClient = useQueryClient();
  const { toast } = useToast();

  return useMutation({
    mutationFn: ({ orderId, status }: { orderId: string; status: OrderStatus }) =>
      ordersApi.updateStatus(orderId, status),
    onSuccess: (updated) => {
      queryClient.invalidateQueries({ queryKey: ['orders'] });
      toast({
        variant: 'success',
        title: `Order #${shortId(updated.id)} → ${updated.status}`,
        description:
          updated.status === 'READY'
            ? 'Async dispatch event published to RabbitMQ.'
            : undefined,
      });
    },
    onError: (err) => {
      toast({
        variant: 'error',
        title: 'Status transition rejected',
        description: extractErrorMessage(err),
      });
    },
  });
}

export function RestaurantOverviewPage() {
  const { data: orders = [], isLoading, isError, error, refetch } = useRestaurantOrders();

  const metrics = useMemo(() => {
    return {
      attention: orders.filter((o) => o.status === 'PLACED').length,
      preparing: orders.filter((o) => o.status === 'ACCEPTED').length,
      ready: orders.filter((o) => o.status === 'READY').length,
      delivered: orders.filter((o) => o.status === 'DELIVERED').length,
    };
  }, [orders]);

  if (isError) return <ErrorBanner message={extractErrorMessage(error)} onRetry={() => refetch()} />;

  const kpis = [
    { label: 'Needs Attention (PLACED)', value: metrics.attention, icon: <Clock className="h-4 w-4 text-[#F04438]" /> },
    { label: 'Preparing (ACCEPTED)', value: metrics.preparing, icon: <ChefHat className="h-4 w-4 text-[#171717]" /> },
    { label: 'Awaiting Rider (READY)', value: metrics.ready, icon: <PackageCheck className="h-4 w-4 text-[#E6A23C]" /> },
    { label: 'Completed (DELIVERED)', value: metrics.delivered, icon: <CheckCircle2 className="h-4 w-4 text-[#16A36A]" /> },
  ];

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-xl font-semibold tracking-tight text-[#171717]">Restaurant Overview</h2>
        <p className="mt-0.5 text-xs text-[#777777]">Live kitchen queue and fulfillment counts from PostgreSQL.</p>
      </div>

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
        {kpis.map((k) => (
          <Card key={k.label}>
            <CardContent className="flex items-start justify-between">
              <div>
                <p className="text-xs font-medium text-[#777777]">{k.label}</p>
                {isLoading ? (
                  <Skeleton className="mt-2 h-8 w-16" />
                ) : (
                  <p className="mt-1.5 text-2xl font-bold tabular-nums text-[#171717]">{k.value}</p>
                )}
              </div>
              <div className="rounded-lg bg-[#F8F8F6] p-2">{k.icon}</div>
            </CardContent>
          </Card>
        ))}
      </div>

      <RestaurantOrdersPage compact />
    </div>
  );
}

export function RestaurantOrdersPage({ compact = false }: { compact?: boolean }) {
  const { data: orders = [], isLoading, isError, error, refetch } = useRestaurantOrders();
  const transition = useOrderTransition();

  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState<string>('ALL');
  const [sortDir, setSortDir] = useState<'desc' | 'asc'>('desc');
  const [pendingAction, setPendingAction] = useState<{ order: OrderResponse; target: OrderStatus } | null>(null);

  const filtered = useMemo(() => {
    return orders
      .filter((o) => {
        if (statusFilter !== 'ALL' && o.status !== statusFilter) return false;
        if (!search.trim()) return true;
        const q = search.toLowerCase();
        return (
          o.id.toLowerCase().includes(q) ||
          o.items.some((i) => i.name.toLowerCase().includes(q))
        );
      })
      .sort((a, b) => {
        const diff = new Date(a.created_at).getTime() - new Date(b.created_at).getTime();
        return sortDir === 'desc' ? -diff : diff;
      });
  }, [orders, search, statusFilter, sortDir]);

  if (isError) return <ErrorBanner message={extractErrorMessage(error)} onRetry={() => refetch()} />;

  return (
    <div className="space-y-4">
      {!compact && (
        <div>
          <h2 className="text-xl font-semibold tracking-tight text-[#171717]">Orders</h2>
          <p className="mt-0.5 text-xs text-[#777777]">
            Accept paid orders, mark food ready for rider dispatch, or cancel before pickup.
          </p>
        </div>
      )}

      <Card>
        <CardHeader className="flex-wrap">
          <div className="relative flex-1 min-w-[200px]">
            <Search className="pointer-events-none absolute left-3 top-2.5 h-3.5 w-3.5 text-[#888888]" />
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Search by order ID or item…"
              className="w-full rounded-lg border border-[#DCDCD5] py-1.5 pr-3 pl-8 text-xs focus:border-[#F04438] focus:outline-none"
            />
          </div>
          <div className="flex items-center gap-2">
            <select
              aria-label="Filter by status"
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
            <select
              aria-label="Sort by creation time"
              value={sortDir}
              onChange={(e) => setSortDir(e.target.value as 'desc' | 'asc')}
              className="rounded-lg border border-[#DCDCD5] bg-white px-2.5 py-1.5 text-xs"
            >
              <option value="desc">Newest first</option>
              <option value="asc">Oldest first</option>
            </select>
          </div>
        </CardHeader>

        <CardContent className="p-0">
          {isLoading ? (
            <div className="space-y-2 p-5">
              <Skeleton className="h-12 w-full" />
              <Skeleton className="h-12 w-full" />
            </div>
          ) : filtered.length === 0 ? (
            <div className="p-6">
              <EmptyState
                title="No matching orders"
                description="Incoming customer orders for your restaurant will appear here automatically."
              />
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-[#F0F0EC] bg-[#FAFAF8] text-[11px] font-medium text-[#777777] uppercase">
                  <tr>
                    <th className="px-4 py-3">Order</th>
                    <th className="px-4 py-3">Items</th>
                    <th className="px-4 py-3">Status</th>
                    <th className="px-4 py-3">Payment</th>
                    <th className="px-4 py-3">Total</th>
                    <th className="px-4 py-3">Created</th>
                    <th className="px-4 py-3 text-right">Actions</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#F0F0EC]">
                  {filtered.map((order) => (
                    <tr key={order.id} className="hover:bg-[#FAFAF8]">
                      <td className="px-4 py-3 font-mono font-medium text-[#171717]">#{shortId(order.id)}</td>
                      <td className="px-4 py-3 text-[#333333]">
                        {order.items.map((i) => `${i.quantity}x ${i.name}`).join(', ')}
                      </td>
                      <td className="px-4 py-3">
                        <OrderStatusBadge status={order.status} />
                      </td>
                      <td className="px-4 py-3">
                        <PaymentStatusBadge status={order.payment_status} />
                      </td>
                      <td className="px-4 py-3 font-medium tabular-nums">{formatCurrency(order.total)}</td>
                      <td className="px-4 py-3 text-[#777777]">{formatDateTime(order.created_at)}</td>
                      <td className="px-4 py-3 text-right">
                        <div className="inline-flex items-center gap-1.5">
                          {order.status === 'PLACED' && (
                            <Button
                              size="sm"
                              variant="secondary"
                              disabled={order.payment_status !== 'SUCCESS' || transition.isPending}
                              title={
                                order.payment_status !== 'SUCCESS'
                                  ? 'Payment must succeed before accepting'
                                  : 'Accept order'
                              }
                              onClick={() => setPendingAction({ order, target: 'ACCEPTED' })}
                            >
                              Accept
                            </Button>
                          )}
                          {order.status === 'ACCEPTED' && (
                            <Button
                              size="sm"
                              variant="success"
                              disabled={transition.isPending}
                              onClick={() => setPendingAction({ order, target: 'READY' })}
                            >
                              Mark Ready
                            </Button>
                          )}
                          {(order.status === 'PLACED' || order.status === 'ACCEPTED' || order.status === 'READY') && (
                            <Button
                              size="sm"
                              variant="outline"
                              disabled={transition.isPending}
                              onClick={() => setPendingAction({ order, target: 'CANCELLED' })}
                            >
                              Cancel
                            </Button>
                          )}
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

      <ConfirmDialog
        open={Boolean(pendingAction)}
        title={
          pendingAction
            ? `Transition Order #${shortId(pendingAction.order.id)} to ${pendingAction.target}?`
            : ''
        }
        description={
          pendingAction?.target === 'READY'
            ? 'Marking this order READY immediately publishes a RabbitMQ dispatch job to find the nearest online rider.'
            : pendingAction?.target === 'CANCELLED'
              ? 'This will cancel the order and release any active rider offer or assignment.'
              : 'Confirm this legal state machine transition.'
        }
        confirmLabel={pendingAction ? `Set ${pendingAction.target}` : 'Confirm'}
        variant={pendingAction?.target === 'CANCELLED' ? 'danger' : 'primary'}
        loading={transition.isPending}
        onConfirm={() => {
          if (!pendingAction) return;
          transition.mutate(
            { orderId: pendingAction.order.id, status: pendingAction.target },
            { onSettled: () => setPendingAction(null) }
          );
        }}
        onClose={() => setPendingAction(null)}
      />
    </div>
  );
}

export function RestaurantKitchenPage() {
  const { data: orders = [], isLoading, isError, error, refetch } = useRestaurantOrders();
  const transition = useOrderTransition();

  if (isError) return <ErrorBanner message={extractErrorMessage(error)} onRetry={() => refetch()} />;

  const columns: Array<{ title: string; status: OrderStatus; nextStatus?: OrderStatus; actionLabel?: string }> = [
    { title: 'NEW (PLACED)', status: 'PLACED', nextStatus: 'ACCEPTED', actionLabel: 'Accept Order' },
    { title: 'PREPARING (ACCEPTED)', status: 'ACCEPTED', nextStatus: 'READY', actionLabel: 'Mark Ready' },
    { title: 'READY (DISPATCHING)', status: 'READY' },
  ];

  return (
    <div className="space-y-4">
      <div>
        <h2 className="text-xl font-semibold tracking-tight text-[#171717]">Kitchen Board</h2>
        <p className="mt-0.5 text-xs text-[#777777]">
          Directly mapped to backend OrderStateMachine states: PLACED → ACCEPTED → READY.
        </p>
      </div>

      {isLoading ? (
        <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
          <Skeleton className="h-64" />
          <Skeleton className="h-64" />
          <Skeleton className="h-64" />
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
          {columns.map((col) => {
            const colOrders = orders.filter((o) => o.status === col.status);
            return (
              <div key={col.status} className="rounded-xl border border-[#E6E6E1] bg-[#F4F4F0] p-3">
                <div className="mb-3 flex items-center justify-between px-1">
                  <span className="text-xs font-semibold tracking-wide text-[#171717]">{col.title}</span>
                  <span className="rounded-full bg-white px-2 py-0.5 text-[11px] font-semibold tabular-nums text-[#555555]">
                    {colOrders.length}
                  </span>
                </div>

                <div className="space-y-3">
                  {colOrders.length === 0 ? (
                    <div className="rounded-lg border border-dashed border-[#DCDCD5] bg-white/70 px-4 py-8 text-center text-xs text-[#888888]">
                      No orders in {col.status}
                    </div>
                  ) : (
                    colOrders.map((o) => (
                      <Card key={o.id}>
                        <CardContent className="space-y-3 p-4">
                          <div className="flex items-center justify-between">
                            <span className="font-mono text-xs font-semibold text-[#171717]">
                              #{shortId(o.id)}
                            </span>
                            <PaymentStatusBadge status={o.payment_status} />
                          </div>
                          <ul className="space-y-1 text-xs text-[#333333]">
                            {o.items.map((i) => (
                              <li key={i.id}>
                                <span className="font-semibold">{i.quantity}×</span> {i.name}
                              </li>
                            ))}
                          </ul>
                          <div className="flex items-center justify-between border-t border-[#F0F0EC] pt-2 text-[11px] text-[#777777]">
                            <span>{formatDateTime(o.created_at)}</span>
                            <span className="font-semibold text-[#171717]">{formatCurrency(o.total)}</span>
                          </div>
                          {col.nextStatus && (
                            <Button
                              size="sm"
                              variant={col.nextStatus === 'READY' ? 'success' : 'primary'}
                              className="w-full"
                              disabled={
                                transition.isPending ||
                                (col.nextStatus === 'ACCEPTED' && o.payment_status !== 'SUCCESS')
                              }
                              onClick={() => transition.mutate({ orderId: o.id, status: col.nextStatus! })}
                            >
                              {col.nextStatus === 'ACCEPTED' && o.payment_status !== 'SUCCESS'
                                ? 'Waiting for Payment'
                                : col.actionLabel}
                            </Button>
                          )}
                        </CardContent>
                      </Card>
                    ))
                  )}
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}

export function RestaurantHistoryPage() {
  const { data: orders = [], isLoading } = useRestaurantOrders();
  const completed = orders.filter((o) => o.status === 'DELIVERED' || o.status === 'CANCELLED');

  return (
    <div className="space-y-4">
      <h2 className="text-xl font-semibold tracking-tight text-[#171717]">Order History</h2>
      <Card>
        <CardContent className="p-0">
          {isLoading ? (
            <div className="p-5"><Skeleton className="h-32 w-full" /></div>
          ) : completed.length === 0 ? (
            <div className="p-6">
              <EmptyState title="No completed or cancelled orders" description="Finished orders will appear here." />
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-[#F0F0EC] bg-[#FAFAF8] text-[11px] text-[#777777] uppercase">
                  <tr>
                    <th className="px-5 py-3">Order</th>
                    <th className="px-5 py-3">Status</th>
                    <th className="px-5 py-3">Total</th>
                    <th className="px-5 py-3">Created</th>
                    <th className="px-5 py-3">Delivered</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#F0F0EC]">
                  {completed.map((o) => (
                    <tr key={o.id}>
                      <td className="px-5 py-3 font-mono font-medium">#{shortId(o.id)}</td>
                      <td className="px-5 py-3"><OrderStatusBadge status={o.status} /></td>
                      <td className="px-5 py-3 tabular-nums">{formatCurrency(o.total)}</td>
                      <td className="px-5 py-3 text-[#777777]">{formatDateTime(o.created_at)}</td>
                      <td className="px-5 py-3 text-[#777777]">{formatDateTime(o.delivered_at)}</td>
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

export function RestaurantSettingsPage() {
  const { session } = useAuth();
  return (
    <div className="max-w-xl space-y-4">
      <h2 className="text-xl font-semibold tracking-tight text-[#171717]">Restaurant Settings</h2>
      <Card>
        <CardHeader><CardTitle>Authenticated Partner Profile</CardTitle></CardHeader>
        <CardContent className="space-y-3 text-xs">
          <div className="flex justify-between">
            <span className="text-[#777777]">Restaurant Actor ID</span>
            <span className="font-mono text-[#171717]">{session?.actorId}</span>
          </div>
          <div className="flex justify-between">
            <span className="text-[#777777]">Email</span>
            <span className="text-[#171717]">{session?.email}</span>
          </div>
          <div className="flex justify-between">
            <span className="text-[#777777]">Role</span>
            <span className="font-medium text-[#171717]">{session?.role}</span>
          </div>
        </CardContent>
      </Card>
    </div>
  );
}
