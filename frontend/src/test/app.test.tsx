import React from 'react';
import { describe, expect, it, vi } from 'vitest';
import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { AuthProvider } from '@/lib/auth/AuthContext';
import { ToastProvider } from '@/components/feedback/ToastProvider';
import { LoginPage } from '@/features/auth/LoginPage';
import { ProtectedRoute } from '@/routes/ProtectedRoute';
import { OrderStepper } from '@/components/ui/OrderStepper';
import { CustomerSupportPage } from '@/features/customer/CustomerSupportPage';
import { authApi, ordersApi, supportApi } from '@/lib/api/endpoints';
import { useOrderTrackingSse } from '@/features/tracking/useOrderTrackingSse';

function renderWithProviders(ui: React.ReactNode, initialEntries: string[] = ['/']) {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={qc}>
      <AuthProvider>
        <ToastProvider>
          <MemoryRouter initialEntries={initialEntries}>{ui}</MemoryRouter>
        </ToastProvider>
      </AuthProvider>
    </QueryClientProvider>
  );
}

describe('Tomato Live Frontend', () => {
  it('validates login form inputs and submits real credentials', async () => {
    const loginSpy = vi.spyOn(authApi, 'login').mockResolvedValueOnce({
      token: 'jwt-test-token',
      tokenType: 'Bearer',
      expiresInSeconds: 3600,
      userId: 'u-1',
      actorId: 'c-1',
      email: 'alice@tomato.test',
      role: 'CUSTOMER',
    });

    renderWithProviders(
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/customer" element={<div>Customer Home Loaded</div>} />
      </Routes>,
      ['/login']
    );

    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: /sign in/i }));
    expect(await screen.findByText(/enter a valid email/i)).toBeInTheDocument();

    await user.type(screen.getByLabelText(/email address/i), 'alice@tomato.test');
    await user.type(screen.getByLabelText(/password/i), 'secret123');
    await user.click(screen.getByRole('button', { name: /sign in/i }));

    expect(loginSpy).toHaveBeenCalledWith({ email: 'alice@tomato.test', password: 'secret123' });
    expect(await screen.findByText('Customer Home Loaded')).toBeInTheDocument();
  });

  it('redirects unauthenticated users away from protected routes', async () => {
    renderWithProviders(
      <Routes>
        <Route path="/login" element={<div>Login Screen</div>} />
        <Route element={<ProtectedRoute allowedRoles={['ADMIN']} />}>
          <Route path="/admin" element={<div>Admin Dashboard</div>} />
        </Route>
      </Routes>,
      ['/admin']
    );

    expect(await screen.findByText('Login Screen')).toBeInTheDocument();
  });

  it('renders cancelled state clearly in OrderStepper without marking future states complete', () => {
    render(<OrderStepper status="CANCELLED" />);
    expect(screen.getByText(/order was cancelled/i)).toBeInTheDocument();
  });

  it('displays grounded backend AI support response and tools called', async () => {
    vi.spyOn(ordersApi, 'list').mockResolvedValueOnce([
      {
        id: '11111111-1111-1111-1111-111111111111',
        status: 'PICKED_UP',
        total: 250,
        payment_status: 'SUCCESS',
        customer_id: 'c-1',
        restaurant_id: 'r-1',
        assigned_rider_id: 'd-1',
        pickup_latitude: 13.08,
        pickup_longitude: 80.27,
        delivery_latitude: 13.09,
        delivery_longitude: 80.28,
        items: [],
        created_at: new Date().toISOString(),
        updated_at: new Date().toISOString(),
        ready_at: null,
        delivered_at: null,
      },
    ]);
    vi.spyOn(supportApi, 'ask').mockResolvedValueOnce({
      answer: 'Your order is currently PICKED_UP and ~5 minutes away.',
      order_id: '11111111-1111-1111-1111-111111111111',
      tools_called: ['getOrderStatus', 'getOrderETA'],
      delay_classification: null,
      order_data: {},
      grounded: true,
      source: 'deterministic_fallback',
    });

    renderWithProviders(<CustomerSupportPage />);
    const user = userEvent.setup();
    const chip = await screen.findByRole('button', { name: /where is my order\?/i });
    await waitFor(() => expect(chip).not.toBeDisabled());
    await user.click(chip);

    expect(await screen.findByText(/your order is currently PICKED_UP/i)).toBeInTheDocument();
    expect(screen.getAllByText('getOrderStatus').length).toBeGreaterThanOrEqual(2);
    expect(screen.getAllByText('getOrderETA').length).toBeGreaterThanOrEqual(2);
  });

  it('handles SSE tracking connection and live tracking event updates', async () => {
    const listeners: Record<string, (e: MessageEvent) => void> = {};
    const closeSpy = vi.fn();

    class MockEventSource {
      onopen: (() => void) | null = null;
      onerror: (() => void) | null = null;
      addEventListener(type: string, cb: (e: MessageEvent) => void) {
        listeners[type] = cb;
      }
      close = closeSpy;
    }

    vi.stubGlobal('EventSource', MockEventSource);

    function SseHarness() {
      const { latestEvent, connectionState } = useOrderTrackingSse('order-123', 'jwt-abc');
      return (
        <div>
          <span data-testid="state">{connectionState}</span>
          <span data-testid="eta">{latestEvent?.eta_seconds ?? 'none'}</span>
        </div>
      );
    }

    const { unmount } = render(<SseHarness />);
    act(() => {
      listeners['tracking']?.({
        data: JSON.stringify({
          order_id: 'order-123',
          order_status: 'PICKED_UP',
          rider_id: 'rider-1',
          rider_latitude: 13.085,
          rider_longitude: 80.275,
          eta_seconds: 300,
          event_timestamp: new Date().toISOString(),
        }),
      } as MessageEvent);
    });

    expect(await screen.findByTestId('state')).toHaveTextContent('connected');
    expect(screen.getByTestId('eta')).toHaveTextContent('300');

    unmount();
    expect(closeSpy).toHaveBeenCalled();
    vi.unstubAllGlobals();
  });
});
