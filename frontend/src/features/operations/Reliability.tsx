import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { apiClient } from '@/lib/api/client';

type Health = {
  offers: number; accepted: number; expired: number; pending: number;
  p50: number | null; p95: number | null; p99: number | null;
  queued: number | null; oldest: number; lag: number; over_capacity: number; duplicates: number;
  streams: number; llm: number; fallback: number;
  zones: {x: number; y: number; waiting: number; oldest: number}[];
};
type Offer = {order_id: string; rider_id: string; offer_status: string; created_at: string; details: string};
type Decision = {
  zone: string; waiting: number; free: number; surge: boolean; radiusKm: number; nearby: number;
  eligible: number; rank: number; distanceKm: number; attempt: number; rankingMs: number;
  batch?: {sequence: string; savedKm: number; addedSeconds: number; partner: string};
};
const panel = 'rounded-xl border border-[#E6E6E1] bg-white p-5 text-xs text-neutral-700';
const seconds = (n: number | null) => n == null ? 'N/A' : Number(n).toFixed(2) + ' s';

export function Reliability() {
  const {data: h, isError} = useQuery({
    queryKey: ['ops','reliability'], refetchInterval: 10000,
    queryFn: async () => (await apiClient.get<Health>('/api/ops/reliability')).data,
  });
  if (!h || isError) return <p className={panel}>{isError ? 'Metrics unavailable' : 'Loading metrics...'}</p>;
  const unsafe = h.over_capacity + h.duplicates > 0;
  return <section className={panel}>
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h3 className="text-sm font-semibold text-neutral-950">Dispatch reliability</h3>
      <strong className={unsafe ? 'text-red-700' : 'text-emerald-700'}>
        {h.over_capacity} riders over capacity / {h.duplicates} duplicate assignments
      </strong>
    </div>
    <p className="mt-2">Ready to acceptance over the last hour / {h.offers} offers, {h.accepted} accepted, {h.expired} expired</p>
    <dl className="my-4 grid grid-cols-3 gap-3 lg:grid-cols-6">
      {[['p50',seconds(h.p50)],['p95',seconds(h.p95)],['p99',seconds(h.p99)],['Queued now',h.queued ?? 'N/A'],
        ['Oldest ready',seconds(h.oldest)],['Outbox lag',seconds(h.lag)]].map(([k,v]) =>
        <div key={k} className="rounded-lg bg-neutral-50 p-2"><dt>{k}</dt><dd className="mt-1 text-base font-semibold tabular-nums">{v}</dd></div>)}
    </dl>
    <p>{h.pending} outstanding offers / This API instance has {h.streams} streams, {h.llm} AI answers and {h.fallback} fallback answers.</p>
    <div className="mt-3 flex flex-wrap gap-2">
      {h.zones.length === 0 ? 'No zones waiting for an offer' : h.zones.map(z =>
        <span key={z.x+'/'+z.y} className={'rounded px-2 py-1 ' + (z.oldest > 30 ? 'bg-red-100' : 'bg-amber-50')}>
          Zone {z.x}/{z.y} / {z.waiting} waiting / oldest {seconds(z.oldest)}
        </span>)}
    </div>
  </section>;
}

export function Decisions() {
  const [order,setOrder] = useState('');
  const {data, isError} = useQuery({
    queryKey: ['ops','decisions',order], refetchInterval: 6000,
    queryFn: async () => (await apiClient.get<Offer[]>('/api/ops/decisions',{params: {orderId: order || undefined}})).data,
  });
  return <section className={panel}>
    <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
      <h3 className="text-sm font-semibold text-neutral-950">Why this rider?</h3>
      <form className="flex gap-2" onSubmit={e => {e.preventDefault(); setOrder(String(new FormData(e.currentTarget).get('order')).trim());}}>
        <input className="min-w-0 rounded border border-neutral-200 px-2 py-1" name="order" aria-label="Order UUID" placeholder="Order UUID or all" />
        <button className="font-semibold text-red-700">Filter</button>
      </form>
    </div>
    <div className="max-h-56 overflow-auto">
      {isError ? 'Decisions unavailable. Check the order ID.' : !data ? 'Loading...' : !data.length ? 'No matching decisions recorded yet.' :
        data.map(o => {
          const d: Decision = JSON.parse(o.details);
          return <details key={o.order_id+o.created_at} className="border-t border-neutral-100 py-2">
            <summary className="cursor-pointer leading-6">
              <b>{o.order_id.slice(0,8)}</b> / Rider {o.rider_id.slice(0,8)} / {d.distanceKm.toFixed(2)} km / {o.offer_status}
              {d.surge && ' / Expanded search'}{d.batch && ' / Shared route'}
            </summary>
            <div className="break-words rounded bg-neutral-50 p-3 leading-6">
              <p>{new Date(o.created_at).toLocaleString()} / Order {o.order_id}</p>
              <p>Zone {d.zone} had {d.waiting} waiting for offers and {d.free} free slots. Attempt {d.attempt} searched {d.radiusKm} km.</p>
              <p>Rank {d.rank} of {d.eligible} eligible among {d.nearby} nearby / {d.rankingMs} ms to selection / Rider {o.rider_id}</p>
              {d.batch && <p>With order {d.batch.partner}, route {d.batch.sequence} saves an estimated {d.batch.savedKm.toFixed(2)} km and adds {d.batch.addedSeconds} s.
                A and B are the original pickup and drop. C and D are the new stops.</p>}
            </div>
          </details>;
        })}
    </div>
  </section>;
}
