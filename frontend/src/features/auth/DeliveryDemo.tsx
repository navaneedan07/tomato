import { lazy, Suspense, useEffect, useRef, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Check, Play, X } from 'lucide-react';
import { API_BASE_URL, apiClient } from '@/lib/api/client';
import type { MapMarkerPoint } from '@/components/maps/TrackingMap';

const MapView = lazy(() => import('@/components/maps/TrackingMap').then(m => ({ default: m.TrackingMap })));
type Run = {
  step: number; status: string; offers: number; assigned: boolean; payment_status: string;
  pickup_latitude: number; pickup_longitude: number; delivery_latitude: number; delivery_longitude: number;
};
type Position = { rider_latitude: number | null; rider_longitude: number | null; eta_seconds: number | null };

export function DeliveryDemo() {
  const dialog = useRef<HTMLDialogElement>(null);
  const [point, setPoint] = useState<Position>();
  const [connected, setConnected] = useState(false);
  const start = useMutation({
    mutationFn: async () => (await apiClient.post<{id: string}>('/api/demo/start', {}, { timeout: 45000 })).data.id,
    onMutate: () => { setPoint(undefined); setConnected(false); },
    retry: false,
  });
  const path = start.data ? '/api/demo/' + start.data : '';
  const state = useQuery({
    queryKey: ['delivery-demo', path], enabled: !!path,
    queryFn: async () => (await apiClient.get<Run>(path)).data,
    refetchInterval: q => q.state.error || [10, -1].includes(q.state.data?.step ?? 0) ? false : 1200,
    retry: 2,
  });
  const run = state.data;
  const done = run?.step === 10 || run?.step === -1;
  useEffect(() => {
    if (!path || done || state.isError) return;
    const stream = new EventSource(API_BASE_URL + path + '/track');
    stream.onopen = () => setConnected(true);
    stream.onerror = () => setConnected(false);
    stream.addEventListener('tracking', e => setPoint(JSON.parse(e.data)));
    return () => stream.close();
  }, [path, done, state.isError]);

  const markers: MapMarkerPoint[] = run ? [
    { id: 'pickup', label: 'Kitchen', kind: 'restaurant', lat: run.pickup_latitude, lng: run.pickup_longitude },
    { id: 'drop', label: 'Customer', kind: 'customer', lat: run.delivery_latitude, lng: run.delivery_longitude },
  ] : [];
  if (point?.rider_latitude != null && point.rider_longitude != null && !done) {
    markers.push({ id: 'driver', label: 'Rider', kind: 'rider', lat: point.rider_latitude, lng: point.rider_longitude });
  }
  const stages = ['Placed', 'Payment verified', 'Kitchen accepted', 'Ready', 'Offer sent', 'Rider assigned', 'Picked up', 'Delivered'];
  const reached = [!!run, run?.payment_status === 'SUCCESS', (run?.step ?? 0) >= 2, (run?.step ?? 0) >= 3,
    !!run?.offers, run?.assigned, (run?.step ?? 0) >= 5, run?.status === 'DELIVERED'];

  return <>
    <button type="button" className="mt-5 flex w-full items-center justify-center gap-2 rounded-lg bg-[#171717] py-3 text-sm font-semibold text-white hover:bg-[#333]"
      onClick={() => { dialog.current?.showModal(); if ((!path || done) && !start.isPending) start.mutate(); }}>
      <Play size={15} fill="currentColor" />{path && !done ? 'View delivery in progress' : 'Run a live delivery demo'}
    </button>
    <dialog ref={dialog} aria-labelledby="demo-title" className="m-auto w-[94vw] max-w-lg rounded-2xl bg-white p-6 text-[#171717] shadow-xl backdrop:bg-black/50">
      <div className="flex items-center justify-between">
        <h2 id="demo-title" className="text-lg font-bold">Chennai delivery</h2>
        <button aria-label="Close demo" onClick={() => dialog.current?.close()}><X size={20}/></button>
      </div>
      <p className="mb-4 text-xs text-neutral-600">Simulated payment and rider on the live dispatch system. No charge.</p>
      {start.isPending && <p role="status">Starting the kitchen and rider...</p>}
      {start.isError && <p role="alert">{start.error.message}</p>}
      {state.isError && <button className="underline" onClick={() => state.refetch()}>Connection interrupted. Reconnect</button>}
      {run && <>
        <Suspense fallback={<div className="h-48 bg-neutral-100" />}>
          <MapView heightClass="h-48" markers={markers} />
        </Suspense>
        <div className="my-4 flex items-center justify-between text-xs font-semibold" role="status">
          <span className="rounded bg-red-50 px-2 py-1 text-red-700">{run.status.replaceAll('_',' ')}</span>
          {done ? (run.step === 10 ? 'Delivery complete' : 'Demo stopped') : connected ? 'Live GPS stream' : 'Connecting to GPS'}
        </div>
        <ol className="grid grid-cols-2 gap-3 text-xs">
          {stages.map((stage,i) => <li key={stage} className="flex items-center gap-2">
            <span className={'grid h-5 w-5 place-items-center rounded-full ' + (reached[i] ? 'bg-emerald-600 text-white' : 'bg-neutral-100')}>
              {reached[i] ? <Check size={14} aria-label="Complete"/> : i+1}
            </span>{stage}
          </li>)}
        </ol>
        {point?.rider_latitude != null && !done && <p className="mt-4 text-xs tabular-nums">
          Rider at {point.rider_latitude.toFixed(4)}, {point.rider_longitude?.toFixed(4)}
          {point.eta_seconds != null && ' / Estimated travel time ' + Math.ceil(point.eta_seconds / 60) + ' min'}
        </p>}
      </>}
    </dialog>
  </>;
}
