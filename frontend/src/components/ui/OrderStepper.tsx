import React from 'react';
import { Check, XCircle } from 'lucide-react';
import { cn, ORDER_STEPS, orderStepIndex } from '@/lib/utils';
import type { OrderStatus } from '@/types/api';

const LABELS: Record<OrderStatus, string> = {
  PLACED: 'Placed',
  ACCEPTED: 'Accepted',
  READY: 'Ready',
  PICKED_UP: 'Picked Up',
  DELIVERED: 'Delivered',
  CANCELLED: 'Cancelled',
};

export function OrderStepper({ status }: { status: OrderStatus }) {
  if (status === 'CANCELLED') {
    return (
      <div className="flex items-center gap-2 rounded-lg border border-[#FECACA] bg-[#FEF2F2] px-3.5 py-2.5 text-xs font-medium text-[#991B1B]">
        <XCircle className="h-4 w-4 shrink-0" />
        <span>Order was cancelled</span>
      </div>
    );
  }

  const currentIndex = orderStepIndex(status);

  return (
    <ol className="grid grid-cols-5 gap-2" aria-label="Order progress">
      {ORDER_STEPS.map((step, idx) => {
        const completed = idx < currentIndex || (idx === currentIndex && status === 'DELIVERED');
        const active = idx === currentIndex && status !== 'DELIVERED';
        return (
          <li key={step} className="flex flex-col items-center text-center">
            <div className="flex w-full items-center">
              <div
                className={cn(
                  'h-0.5 flex-1',
                  idx === 0 ? 'bg-transparent' : idx <= currentIndex ? 'bg-[#16A36A]' : 'bg-[#E5E5E0]'
                )}
              />
              <div
                className={cn(
                  'flex h-6 w-6 shrink-0 items-center justify-center rounded-full border text-[11px] font-semibold transition-colors',
                  completed
                    ? 'border-[#16A36A] bg-[#16A36A] text-white'
                    : active
                      ? 'border-[#F04438] bg-[#FEF2F2] text-[#F04438] ring-4 ring-[#F04438]/10'
                      : 'border-[#DCDCD5] bg-white text-[#999999]'
                )}
              >
                {completed ? <Check className="h-3.5 w-3.5" /> : idx + 1}
              </div>
              <div
                className={cn(
                  'h-0.5 flex-1',
                  idx === ORDER_STEPS.length - 1 ? 'bg-transparent' : idx < currentIndex ? 'bg-[#16A36A]' : 'bg-[#E5E5E0]'
                )}
              />
            </div>
            <span
              className={cn(
                'mt-1.5 text-[11px] font-medium',
                completed || active ? 'text-[#171717]' : 'text-[#888888]'
              )}
            >
              {LABELS[step]}
            </span>
          </li>
        );
      })}
    </ol>
  );
}
