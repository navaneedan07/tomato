import React, { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ArrowLeft, MessageSquareText, Radio, XCircle } from 'lucide-react';
import { ordersApi } from '@/lib/api/endpoints';
import { extractErrorMessage } from '@/lib/api/client';
import { formatCurrency, formatDateTime, shortId } from '@/lib/utils';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { OrderStatusBadge, PaymentStatusBadge } from '@/components/ui/Badge';
import { OrderStepper } from '@/components/ui/OrderStepper';
import { ErrorBanner, Skeleton } from '@/components/feedback/FeedbackStates';
import { ConfirmDialog } from '@/components/feedback/ConfirmDialog';
import { useToast } from '@/components/feedback/ToastProvider';

export function CustomerOrderDetailPage() {
  const { id } = useParams<{ id: string }>();
  const queryClient = useQueryClient();
  const { toast } = useToast();
  const [confirmCancel, setConfirmCancel] = useState(false);

  const orderQuery = useQuery({
    queryKey: ['order', id],
    queryFn: () => ordersApi.getById(id!),
    enabled: Boolean(id),
  });

  const timelineQuery = useQuery({
    queryKey: ['order-timeline', id],
    queryFn: () => ordersApi.getTimeline(id!),
    enabled: Boolean(id),
  });

  const cancelMutation = useMutation({
    mutationFn: () => ordersApi.updateStatus(id!, 'CANCELLED'),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['order', id] });
      queryClient.invalidateQueries({ queryKey: ['order-timeline', id] });
      queryClient.invalidateQueries({ queryKey: ['orders'] });
      toast({ variant: 'success', title: 'Order cancelled' });
      setConfirmCancel(false);
    },
    onError: (err) => {
      toast({ variant: 'error', title: 'Unable to cancel order', description: extractErrorMessage(err) });
      setConfirmCancel(false);
    },
  });

  if (orderQuery.isLoading) {
    return (
      <div className="space-y-4">
        <Skeleton className="h-32 w-full" />
        <Skeleton className="h-64 w-full" />
      </div>
    );
  }

  if (orderQuery.isError || !orderQuery.data) {
    return (
      <ErrorBanner
        message={extractErrorMessage(orderQuery.error)}
        onRetry={() => orderQuery.refetch()}
      />
    );
  }

  const order = orderQuery.data;
  const canCancel = order.status === 'PLACED' || order.status === 'ACCEPTED' || order.status === 'READY';

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <Link to="/customer" className="rounded-lg border border-[#E6E6E1] bg-white p-2 text-[#555555] hover:bg-[#F5F5F2]">
            <ArrowLeft className="h-4 w-4" />
          </Link>
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <h2 className="text-lg font-semibold tracking-tight text-[#171717]">
                Order #{shortId(order.id)}
              </h2>
              <OrderStatusBadge status={order.status} />
              <PaymentStatusBadge status={order.payment_status} />
            </div>
            <p className="mt-0.5 font-mono text-[11px] text-[#777777]">{order.id}</p>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <Link to={`/customer/support?orderId=${order.id}`}>
            <Button variant="outline" size="sm">
              <MessageSquareText className="h-3.5 w-3.5" />
              Ask AI Support
            </Button>
          </Link>
          <Link to={`/customer/orders/${order.id}/track`}>
            <Button size="sm">
              <Radio className="h-3.5 w-3.5" />
              Live Tracking
            </Button>
          </Link>
          {canCancel && (
            <Button variant="danger" size="sm" onClick={() => setConfirmCancel(true)}>
              <XCircle className="h-3.5 w-3.5" />
              Cancel
            </Button>
          )}
        </div>
      </div>

      <Card>
        <CardContent>
          <OrderStepper status={order.status} />
        </CardContent>
      </Card>

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <CardHeader>
            <CardTitle>Items & Summary</CardTitle>
            <span className="text-sm font-semibold tabular-nums text-[#171717]">
              {formatCurrency(order.total)}
            </span>
          </CardHeader>
          <CardContent className="p-0">
            <table className="w-full text-left text-xs">
              <thead className="border-b border-[#F0F0EC] bg-[#FAFAF8] text-[11px] text-[#777777] uppercase">
                <tr>
                  <th className="px-5 py-3">Item</th>
                  <th className="px-5 py-3">Qty</th>
                  <th className="px-5 py-3 text-right">Unit Price</th>
                  <th className="px-5 py-3 text-right">Subtotal</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#F0F0EC]">
                {order.items.map((item) => (
                  <tr key={item.id}>
                    <td className="px-5 py-3 font-medium text-[#171717]">{item.name}</td>
                    <td className="px-5 py-3 tabular-nums text-[#555555]">{item.quantity}</td>
                    <td className="px-5 py-3 text-right tabular-nums text-[#555555]">
                      {formatCurrency(item.unit_price)}
                    </td>
                    <td className="px-5 py-3 text-right font-medium tabular-nums text-[#171717]">
                      {formatCurrency(item.unit_price * item.quantity)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <CardTitle>Order Timeline</CardTitle>
          </CardHeader>
          <CardContent>
            {timelineQuery.isLoading ? (
              <Skeleton className="h-32 w-full" />
            ) : (timelineQuery.data ?? []).length === 0 ? (
              <p className="text-xs text-[#777777]">No status transitions recorded yet.</p>
            ) : (
              <ol className="space-y-4 border-l border-[#E6E6E1] pl-4">
                {(timelineQuery.data ?? []).map((entry) => (
                  <li key={entry.id} className="relative">
                    <span className="absolute -left-[21px] top-1 h-2.5 w-2.5 rounded-full border-2 border-white bg-[#171717]" />
                    <p className="text-xs font-semibold text-[#171717]">{entry.new_status}</p>
                    <p className="text-[11px] text-[#777777]">{formatDateTime(entry.created_at)}</p>
                    <p className="font-mono text-[10px] text-[#999999]">{entry.changed_by}</p>
                  </li>
                ))}
              </ol>
            )}
          </CardContent>
        </Card>
      </div>

      <ConfirmDialog
        open={confirmCancel}
        title="Cancel this order?"
        description="Cancellation is permitted only before rider pickup. This action cannot be undone."
        confirmLabel="Cancel Order"
        variant="danger"
        loading={cancelMutation.isPending}
        onConfirm={() => cancelMutation.mutate()}
        onClose={() => setConfirmCancel(false)}
      />
    </div>
  );
}
