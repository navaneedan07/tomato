import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { fireEvent, render, screen } from '@testing-library/react';
import { afterEach, expect, test, vi } from 'vitest';
import { apiClient } from '@/lib/api/client';
import { DeliveryDemo } from './DeliveryDemo';

vi.mock('@/components/maps/TrackingMap', () => ({ TrackingMap: () => <div>Delivery map</div> }));

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

test('starts one run, follows server state and closes tracking at delivery', async () => {
  const close = vi.fn();
  vi.stubGlobal('EventSource', class {
    addEventListener = vi.fn();
    close = close;
  });
  const client = new QueryClient();
  const start = vi.spyOn(apiClient, 'post').mockResolvedValue({ data: { id: 'run' } });
  vi.spyOn(apiClient, 'get').mockResolvedValue({ data: { step: 3, status: 'READY', payment_status: 'SUCCESS' } });
  const {container} = render(<QueryClientProvider client={client}><DeliveryDemo /></QueryClientProvider>);
  const dialog = container.querySelector('dialog')!;
  dialog.showModal = () => dialog.setAttribute('open','');
  fireEvent.click(screen.getByText('Run a live delivery demo'));
  expect(await screen.findByText('READY')).toBeVisible();
  expect(start).toHaveBeenCalledTimes(1);
  client.setQueryData(['delivery-demo','/api/demo/run'], {step: 10, status: 'DELIVERED', assigned: true, offers: 1});
  expect(await screen.findByText('Delivery complete')).toBeVisible();
  expect(close).toHaveBeenCalled();
});
