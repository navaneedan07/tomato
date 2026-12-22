import React from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { AuthProvider, roleHomePath, useAuth } from '@/lib/auth/AuthContext';
import { ToastProvider } from '@/components/feedback/ToastProvider';
import { ErrorBoundary } from '@/components/feedback/ErrorBoundary';
import { ProtectedRoute } from '@/routes/ProtectedRoute';
import { NotFoundPage } from '@/routes/NotFoundPage';
import { LoginPage } from '@/features/auth/LoginPage';
const RegisterPage = React.lazy(() => import('@/features/auth/RegisterPage').then(m => ({ default: m.RegisterPage })));
const CustomerLayout = React.lazy(() => import('@/features/customer/CustomerLayout').then(m => ({ default: m.CustomerLayout })));
const CustomerHomePage = React.lazy(() => import('@/features/customer/CustomerHomePage').then(m => ({ default: m.CustomerHomePage })));
const CustomerOrderDetailPage = React.lazy(() => import('@/features/customer/CustomerOrderDetailPage').then(m => ({ default: m.CustomerOrderDetailPage })));
const CustomerTrackingPage = React.lazy(() => import('@/features/customer/CustomerTrackingPage').then(m => ({ default: m.CustomerTrackingPage })));
const CustomerSupportPage = React.lazy(() => import('@/features/customer/CustomerSupportPage').then(m => ({ default: m.CustomerSupportPage })));
const RestaurantLayout = React.lazy(() => import('@/features/restaurant/RestaurantLayout').then(m => ({ default: m.RestaurantLayout })));
const RestaurantHistoryPage = React.lazy(() => import('@/features/restaurant/RestaurantPages').then(m => ({ default: m.RestaurantHistoryPage })));
const RestaurantKitchenPage = React.lazy(() => import('@/features/restaurant/RestaurantPages').then(m => ({ default: m.RestaurantKitchenPage })));
const RestaurantOrdersPage = React.lazy(() => import('@/features/restaurant/RestaurantPages').then(m => ({ default: m.RestaurantOrdersPage })));
const RestaurantOverviewPage = React.lazy(() => import('@/features/restaurant/RestaurantPages').then(m => ({ default: m.RestaurantOverviewPage })));
const RestaurantSettingsPage = React.lazy(() => import('@/features/restaurant/RestaurantPages').then(m => ({ default: m.RestaurantSettingsPage })));
const RiderAppPage = React.lazy(() => import('@/features/rider/RiderAppPage').then(m => ({ default: m.RiderAppPage })));
const AdminLayout = React.lazy(() => import('@/features/operations/AdminLayout').then(m => ({ default: m.AdminLayout })));
const AdminAiOpsPage = React.lazy(() => import('@/features/operations/AdminPages').then(m => ({ default: m.AdminAiOpsPage })));
const AdminAnalyticsPage = React.lazy(() => import('@/features/operations/AdminPages').then(m => ({ default: m.AdminAnalyticsPage })));
const AdminDispatchPage = React.lazy(() => import('@/features/operations/AdminPages').then(m => ({ default: m.AdminDispatchPage })));
const AdminOrdersPage = React.lazy(() => import('@/features/operations/AdminPages').then(m => ({ default: m.AdminOrdersPage })));
const AdminOverviewPage = React.lazy(() => import('@/features/operations/AdminPages').then(m => ({ default: m.AdminOverviewPage })));
const AdminPaymentsPage = React.lazy(() => import('@/features/operations/AdminPages').then(m => ({ default: m.AdminPaymentsPage })));
const AdminRidersPage = React.lazy(() => import('@/features/operations/AdminPages').then(m => ({ default: m.AdminRidersPage })));
const AdminSettingsPage = React.lazy(() => import('@/features/operations/AdminPages').then(m => ({ default: m.AdminSettingsPage })));

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 1,
      staleTime: 3000,
      refetchOnWindowFocus: false,
    },
  },
});

function RootRedirect() {
  const { session, isAuthenticated } = useAuth();
  if (!isAuthenticated || !session) {
    return <Navigate to="/login" replace />;
  }
  return <Navigate to={roleHomePath(session.role)} replace />;
}

export function App() {
  return (
    <ErrorBoundary>
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <ToastProvider>
            <BrowserRouter>
              <React.Suspense fallback={<div role="status" className="p-8 text-sm text-gray-600">Loading dashboard…</div>}>
              <Routes>
                <Route path="/" element={<RootRedirect />} />
                <Route path="/login" element={<LoginPage />} />
                <Route path="/register" element={<RegisterPage />} />

                {/* Customer Routes */}
                <Route element={<ProtectedRoute allowedRoles={['CUSTOMER']} />}>
                  <Route path="/customer" element={<CustomerLayout />}>
                    <Route index element={<CustomerHomePage />} />
                    <Route path="orders/:id" element={<CustomerOrderDetailPage />} />
                    <Route path="orders/:id/track" element={<CustomerTrackingPage />} />
                    <Route path="support" element={<CustomerSupportPage />} />
                  </Route>
                </Route>

                {/* Restaurant Routes */}
                <Route element={<ProtectedRoute allowedRoles={['RESTAURANT']} />}>
                  <Route path="/restaurant" element={<RestaurantLayout />}>
                    <Route index element={<RestaurantOverviewPage />} />
                    <Route path="orders" element={<RestaurantOrdersPage />} />
                    <Route path="kitchen" element={<RestaurantKitchenPage />} />
                    <Route path="history" element={<RestaurantHistoryPage />} />
                    <Route path="settings" element={<RestaurantSettingsPage />} />
                  </Route>
                </Route>

                {/* Rider Routes */}
                <Route element={<ProtectedRoute allowedRoles={['RIDER']} />}>
                  <Route path="/rider" element={<RiderAppPage />} />
                </Route>

                {/* Admin / Operations Routes */}
                <Route element={<ProtectedRoute allowedRoles={['ADMIN']} />}>
                  <Route path="/admin" element={<AdminLayout />}>
                    <Route index element={<AdminOverviewPage />} />
                    <Route path="dispatch" element={<AdminDispatchPage />} />
                    <Route path="orders" element={<AdminOrdersPage />} />
                    <Route path="riders" element={<AdminRidersPage />} />
                    <Route path="payments" element={<AdminPaymentsPage />} />
                    <Route path="analytics" element={<AdminAnalyticsPage />} />
                    <Route path="ai-ops" element={<AdminAiOpsPage />} />
                    <Route path="settings" element={<AdminSettingsPage />} />
                  </Route>
                </Route>

                <Route path="*" element={<NotFoundPage />} />
              </Routes>
              </React.Suspense>
            </BrowserRouter>
          </ToastProvider>
        </AuthProvider>
      </QueryClientProvider>
    </ErrorBoundary>
  );
}

export default App;
