import React from 'react';
import { Navigate, Outlet } from 'react-router-dom';
import { roleHomePath, useAuth } from '@/lib/auth/AuthContext';
import type { UserRole } from '@/types/api';

export function ProtectedRoute({ allowedRoles }: { allowedRoles?: UserRole[] }) {
  const { session, isAuthenticated } = useAuth();

  if (!isAuthenticated || !session) {
    return <Navigate to="/login" replace />;
  }

  if (allowedRoles && !allowedRoles.includes(session.role)) {
    return <Navigate to={roleHomePath(session.role)} replace />;
  }

  return <Outlet />;
}
