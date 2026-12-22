import React from 'react';
import { Outlet } from 'react-router-dom';
import { ChefHat, ClipboardList, History, LayoutDashboard, Settings } from 'lucide-react';
import { AppShell, type NavItem } from '@/components/layout/AppShell';

const NAV_ITEMS: NavItem[] = [
  { to: '/restaurant', label: 'Overview', icon: <LayoutDashboard className="h-4 w-4" />, end: true },
  { to: '/restaurant/orders', label: 'Orders', icon: <ClipboardList className="h-4 w-4" /> },
  { to: '/restaurant/kitchen', label: 'Kitchen Board', icon: <ChefHat className="h-4 w-4" /> },
  { to: '/restaurant/history', label: 'Order History', icon: <History className="h-4 w-4" /> },
  { to: '/restaurant/settings', label: 'Settings', icon: <Settings className="h-4 w-4" /> },
];

export function RestaurantLayout() {
  return (
    <AppShell navItems={NAV_ITEMS} title="Restaurant Operations">
      <Outlet />
    </AppShell>
  );
}
