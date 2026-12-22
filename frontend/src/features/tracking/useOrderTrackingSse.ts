import { useEffect, useRef, useState } from 'react';
import { ordersApi } from '@/lib/api/endpoints';
import type { TrackingEvent } from '@/types/api';

export type SseConnectionState = 'connecting' | 'connected' | 'reconnecting' | 'unavailable';

export function useOrderTrackingSse(orderId: string | undefined, token: string | null) {
  const [latestEvent, setLatestEvent] = useState<TrackingEvent | null>(null);
  const [connectionState, setConnectionState] = useState<SseConnectionState>('connecting');
  const [lastHeartbeatAt, setLastHeartbeatAt] = useState<string | null>(null);
  const retryCountRef = useRef(0);

  useEffect(() => {
    if (!orderId || !token || typeof EventSource === 'undefined') {
      setConnectionState('unavailable');
      return;
    }

    let closed = false;
    let source: EventSource | null = null;
    let reconnectTimer: number | null = null;

    const connect = () => {
      if (closed) return;
      setConnectionState(retryCountRef.current === 0 ? 'connecting' : 'reconnecting');

      const url = ordersApi.trackingStreamUrl(orderId, token);
      source = new EventSource(url);

      source.onopen = () => {
        if (closed) return;
        retryCountRef.current = 0;
        setConnectionState('connected');
      };

      source.addEventListener('tracking', (evt) => {
        if (closed) return;
        try {
          const parsed = JSON.parse((evt as MessageEvent).data) as TrackingEvent;
          setLatestEvent(parsed);
          setConnectionState('connected');
        } catch {
          // Ignore malformed event payload
        }
      });

      source.addEventListener('heartbeat', (evt) => {
        if (closed) return;
        try {
          const parsed = JSON.parse((evt as MessageEvent).data) as { timestamp?: string };
          setLastHeartbeatAt(parsed.timestamp ?? new Date().toISOString());
          setConnectionState('connected');
        } catch {
          setLastHeartbeatAt(new Date().toISOString());
        }
      });

      source.onerror = () => {
        if (closed) return;
        source?.close();
        retryCountRef.current += 1;
        if (retryCountRef.current > 5) {
          setConnectionState('unavailable');
          return;
        }
        setConnectionState('reconnecting');
        const delayMs = Math.min(10000, 1500 * retryCountRef.current);
        reconnectTimer = window.setTimeout(connect, delayMs);
      };
    };

    connect();

    return () => {
      closed = true;
      if (reconnectTimer) window.clearTimeout(reconnectTimer);
      source?.close();
    };
  }, [orderId, token]);

  return { latestEvent, connectionState, lastHeartbeatAt };
}
