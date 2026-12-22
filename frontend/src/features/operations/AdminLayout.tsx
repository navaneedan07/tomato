import React from 'react';
import { Outlet } from 'react-router-dom';
import {
  Activity,
  BarChart3,
  Bike,
  ClipboardList,
  CreditCard,
  LayoutDashboard,
  Map,
  Settings,
  Sparkles,
} from 'lucide-react';
import { AppShell, type NavItem } from '@/components/layout/AppShell';

const NAV_ITEMS: NavItem[] = [
  { to: '/admin', label: 'Overview', icon: <LayoutDashboard className="h-4 w-4" />, end: true },
  { to: '/admin/dispatch', label: 'Live Dispatch', icon: <Map className="h-4 w-4" /> },
  { to: '/admin/orders', label: 'Orders', icon: <ClipboardList className="h-4 w-4" /> },
  { to: '/admin/riders', label: 'Riders', icon: <Bike className="h-4 w-4" /> },
  { to: '/admin/payments', label: 'Payments', icon: <CreditCard className="h-4 w-4" /> },
  { to: '/admin/analytics', label: 'Delivery Analytics', icon: <BarChart3 className="h-4 w-4" /> },
  { to: '/admin/ai-ops', label: 'AI Operations', icon: <Sparkles className="h-4 w-4" /> },
  { to: '/admin/settings', label: 'Settings', icon: <Settings className="h-4 w-4" /> },
];

export function AdminLayout() {
  return (
    <AppShell navItems={NAV_ITEMS} title="Operations Control Center">
      <Outlet />
    </AppShell>
  );
}

export { Activity };
