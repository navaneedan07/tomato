import React, { useEffect, useRef } from 'react';
import L from 'leaflet';
import { MapPinOff } from 'lucide-react';

export interface MapMarkerPoint {
  id: string;
  lat: number;
  lng: number;
  kind: 'restaurant' | 'rider' | 'customer' | 'rider-busy' | 'rider-offline';
  label: string;
  popupHtml?: string;
  onClick?: () => void;
}

const MARKER_STYLES: Record<MapMarkerPoint['kind'], { bg: string; letter: string }> = {
  restaurant: { bg: '#171717', letter: 'R' },
  rider: { bg: '#F04438', letter: 'D' },
  'rider-busy': { bg: '#E6A23C', letter: 'D' },
  'rider-offline': { bg: '#888888', letter: 'D' },
  customer: { bg: '#16A36A', letter: 'C' },
};

function createPinIcon(kind: MapMarkerPoint['kind']) {
  const style = MARKER_STYLES[kind];
  return L.divIcon({
    className: '',
    html: `<div class="tomato-marker-pin" style="width:28px;height:28px;background:${style.bg};color:#fff;font-size:11px;font-weight:700;">${style.letter}</div>`,
    iconSize: [28, 28],
    iconAnchor: [14, 14],
  });
}

export function TrackingMap({
  markers,
  heightClass = 'h-[420px]',
  emptyMessage = 'No live coordinates available yet.',
}: {
  markers: MapMarkerPoint[];
  heightClass?: string;
  emptyMessage?: string;
}) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<L.Map | null>(null);
  const layerGroupRef = useRef<L.LayerGroup | null>(null);

  const validMarkers = markers.filter(
    (m) => Number.isFinite(m.lat) && Number.isFinite(m.lng) && Math.abs(m.lat) <= 90 && Math.abs(m.lng) <= 180
  );

  useEffect(() => {
    if (!containerRef.current || mapRef.current) return;

    const map = L.map(containerRef.current, {
      zoomControl: true,
      scrollWheelZoom: true,
    }).setView([13.0827, 80.2707], 13);

    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
      attribution: '&copy; OpenStreetMap contributors',
      maxZoom: 19,
    }).addTo(map);

    layerGroupRef.current = L.layerGroup().addTo(map);
    mapRef.current = map;

    return () => {
      map.remove();
      mapRef.current = null;
      layerGroupRef.current = null;
    };
  }, []);

  useEffect(() => {
    const map = mapRef.current;
    const group = layerGroupRef.current;
    if (!map || !group) return;

    group.clearLayers();
    if (validMarkers.length === 0) return;

    const bounds = L.latLngBounds([]);
    for (const m of validMarkers) {
      const marker = L.marker([m.lat, m.lng], { icon: createPinIcon(m.kind), title: m.label });
      if (m.popupHtml) {
        marker.bindPopup(m.popupHtml);
      } else {
        marker.bindTooltip(m.label, { direction: 'top', offset: [0, -14] });
      }
      if (m.onClick) {
        marker.on('click', m.onClick);
      }
      marker.addTo(group);
      bounds.extend([m.lat, m.lng]);
    }

    if (validMarkers.length === 1) {
      map.setView([validMarkers[0].lat, validMarkers[0].lng], 15, { animate: false });
    } else if (bounds.isValid()) {
      map.fitBounds(bounds, { padding: [44, 44], maxZoom: 16, animate: false });
    }
  }, [validMarkers]);

  return (
    <div className="relative overflow-hidden rounded-xl border border-[#E6E6E1] bg-white">
      <div ref={containerRef} className={`w-full ${heightClass}`} aria-label="Live delivery map" />

      {validMarkers.length === 0 && (
        <div className="absolute inset-0 z-10 flex flex-col items-center justify-center bg-white/90 p-6 text-center backdrop-blur-[1px]">
          <MapPinOff className="h-6 w-6 text-[#888888]" />
          <p className="mt-2 text-sm font-medium text-[#171717]">Map coordinates unavailable</p>
          <p className="mt-1 max-w-xs text-xs text-[#777777]">{emptyMessage}</p>
        </div>
      )}

      {/* Clean Legend */}
      <div className="flex flex-wrap items-center gap-4 border-t border-[#F0F0EC] bg-[#FAFAF8] px-4 py-2 text-[11px] text-[#555555]">
        <span className="inline-flex items-center gap-1.5">
          <span className="h-2.5 w-2.5 rounded-full bg-[#171717]" /> Restaurant (Pickup)
        </span>
        <span className="inline-flex items-center gap-1.5">
          <span className="h-2.5 w-2.5 rounded-full bg-[#F04438]" /> Rider (Live)
        </span>
        <span className="inline-flex items-center gap-1.5">
          <span className="h-2.5 w-2.5 rounded-full bg-[#16A36A]" /> Customer (Drop-off)
        </span>
      </div>
    </div>
  );
}
