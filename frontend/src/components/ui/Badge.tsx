import React from 'react';
import { cn } from '@/lib/utils';
import type { OfferStatus, OrderStatus, PaymentStatus, RiderAvailabilityStatus } from '@/types/api';

type Tone = 'neutral' | 'red' | 'green' | 'amber' | 'blue' | 'ink';

const TONE_CLASSES: Record<Tone, string> = {
  neutral: 'bg-[#F2F2EE] text-[#555555] border-[#E4E4DF]',
  red: 'bg-[#FEF2F2] text-[#C92A24] border-[#FECACA]',
  green: 'bg-[#ECFDF5] text-[#15803D] border-[#BBF7D0]',
  amber: 'bg-[#FFFBEB] text-[#B45309] border-[#FDE68A]',
  blue: 'bg-[#EFF6FF] text-[#1D4ED8] border-[#BFDBFE]',
  ink: 'bg-[#171717] text-white border-[#171717]',
};

export function Badge({
  tone = 'neutral',
  className,
  children,
}: {
  tone?: Tone;
  className?: string;
  children: React.ReactNode;
}) {
  return (
    <span
      className={cn(
        'inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-[11px] font-medium tracking-wide',
        TONE_CLASSES[tone],
        className
      )}
    >
      {children}
    </span>
  );
}

export function OrderStatusBadge({ status }: { status: OrderStatus }) {
  const tone: Tone =
    status === 'DELIVERED'
      ? 'green'
      : status === 'CANCELLED'
        ? 'red'
        : status === 'PICKED_UP'
          ? 'blue'
          : status === 'READY'
            ? 'amber'
            : status === 'ACCEPTED'
              ? 'ink'
              : 'neutral';
  return <Badge tone={tone}>{status.replace('_', ' ')}</Badge>;
}

export function PaymentStatusBadge({ status }: { status: PaymentStatus }) {
  const tone: Tone = status === 'SUCCESS' ? 'green' : status === 'FAILED' ? 'red' : 'amber';
  return <Badge tone={tone}>PAY {status}</Badge>;
}

export function RiderStatusBadge({ status, online }: { status: RiderAvailabilityStatus; online?: boolean }) {
  if (online === false || status === 'OFFLINE') return <Badge tone="neutral">OFFLINE</Badge>;
  if (status === 'BUSY') return <Badge tone="amber">BUSY</Badge>;
  return (
    <Badge tone="green">
      <span className="h-1.5 w-1.5 rounded-full bg-[#16A36A]" />
      ONLINE
    </Badge>
  );
}

export function OfferStatusBadge({ status }: { status: OfferStatus }) {
  const tone: Tone =
    status === 'ACCEPTED'
      ? 'green'
      : status === 'PENDING'
        ? 'amber'
        : status === 'EXPIRED' || status === 'REJECTED'
          ? 'red'
          : 'neutral';
  return <Badge tone={tone}>{status}</Badge>;
}
