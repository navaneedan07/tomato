import React, { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { AlertCircle } from 'lucide-react';
import { authApi } from '@/lib/api/endpoints';
import { extractErrorMessage } from '@/lib/api/client';
import { roleHomePath, useAuth } from '@/lib/auth/AuthContext';
import { BrandWordmark } from '@/components/layout/AppShell';
import { Button } from '@/components/ui/Button';
import type { UserRole } from '@/types/api';

const registerSchema = z
  .object({
    name: z.string().min(2, 'Name must be at least 2 characters'),
    email: z.string().email('Enter a valid email address'),
    password: z.string().min(6, 'Password must be at least 6 characters'),
    role: z.enum(['CUSTOMER', 'RESTAURANT', 'RIDER']),
    phone: z.string().optional(),
    latitude: z.string().optional(),
    longitude: z.string().optional(),
    capacity: z.string().optional(),
  })
  .superRefine((val, ctx) => {
    if (val.role === 'RESTAURANT') {
      const lat = Number(val.latitude);
      const lng = Number(val.longitude);
      if (!val.latitude || Number.isNaN(lat) || lat < -90 || lat > 90) {
        ctx.addIssue({ code: 'custom', path: ['latitude'], message: 'Valid latitude (-90 to 90) is required' });
      }
      if (!val.longitude || Number.isNaN(lng) || lng < -180 || lng > 180) {
        ctx.addIssue({ code: 'custom', path: ['longitude'], message: 'Valid longitude (-180 to 180) is required' });
      }
    }
  });

type RegisterFormValues = z.infer<typeof registerSchema>;

export function RegisterPage() {
  const navigate = useNavigate();
  const { setSessionFromAuth } = useAuth();
  const [apiError, setApiError] = useState<string | null>(null);

  const {
    register,
    handleSubmit,
    watch,
    formState: { errors, isSubmitting },
  } = useForm<RegisterFormValues>({
    resolver: zodResolver(registerSchema),
    defaultValues: {
      role: 'CUSTOMER',
      latitude: '13.0827',
      longitude: '80.2707',
      capacity: '2',
    },
  });

  const selectedRole = watch('role') as UserRole;

  const onSubmit = async (values: RegisterFormValues) => {
    setApiError(null);
    try {
      const auth = await authApi.register({
        name: values.name.trim(),
        email: values.email.trim(),
        password: values.password,
        role: values.role,
        phone: values.phone?.trim() || undefined,
        latitude: values.role === 'RESTAURANT' ? Number(values.latitude) : undefined,
        longitude: values.role === 'RESTAURANT' ? Number(values.longitude) : undefined,
        capacity: values.role === 'RIDER' && values.capacity ? Number(values.capacity) : undefined,
      });
      setSessionFromAuth(auth);
      navigate(roleHomePath(auth.role), { replace: true });
    } catch (err) {
      setApiError(extractErrorMessage(err));
    }
  };

  return (
    <div className="flex min-h-screen flex-col items-center justify-center bg-[#F8F8F6] p-6">
      <div className="mb-6">
        <BrandWordmark />
      </div>

      <div className="w-full max-w-md rounded-2xl border border-[#E6E6E1] bg-white p-7 shadow-xs">
        <h1 className="text-lg font-semibold tracking-tight text-[#171717]">Create a Tomato Live account</h1>
        <p className="mt-1 text-xs text-[#777777]">
          Register directly with the backend as a Customer, Restaurant, Rider, or Operations Admin.
        </p>

        {apiError && (
          <div
            role="alert"
            className="mt-4 flex items-center gap-2 rounded-lg border border-[#FECACA] bg-[#FEF2F2] px-3 py-2.5 text-xs text-[#991B1B]"
          >
            <AlertCircle className="h-4 w-4 shrink-0" />
            <span>{apiError}</span>
          </div>
        )}

        <form onSubmit={handleSubmit(onSubmit)} className="mt-5 space-y-4" noValidate>
          <div>
            <label htmlFor="role" className="block text-xs font-medium text-[#171717]">
              Account role
            </label>
            <select
              id="role"
              {...register('role')}
              className="mt-1.5 w-full rounded-lg border border-[#DCDCD5] bg-white px-3 py-2 text-sm text-[#171717] focus:border-[#F04438] focus:outline-none"
            >
              <option value="CUSTOMER">Customer</option>
              <option value="RESTAURANT">Restaurant Partner</option>
              <option value="RIDER">Delivery Rider</option>
            </select>
          </div>

          <div>
            <label htmlFor="name" className="block text-xs font-medium text-[#171717]">
              {selectedRole === 'RESTAURANT' ? 'Restaurant name' : 'Full name'}
            </label>
            <input
              id="name"
              type="text"
              placeholder={selectedRole === 'RESTAURANT' ? 'Madras Spice Kitchen' : 'Priya Sharma'}
              {...register('name')}
              className="mt-1.5 w-full rounded-lg border border-[#DCDCD5] px-3 py-2 text-sm focus:border-[#F04438] focus:outline-none"
            />
            {errors.name && <p className="mt-1 text-xs text-[#DC3545]">{errors.name.message}</p>}
          </div>

          <div>
            <label htmlFor="reg-email" className="block text-xs font-medium text-[#171717]">
              Email address
            </label>
            <input
              id="reg-email"
              type="email"
              placeholder="name@domain.com"
              {...register('email')}
              className="mt-1.5 w-full rounded-lg border border-[#DCDCD5] px-3 py-2 text-sm focus:border-[#F04438] focus:outline-none"
            />
            {errors.email && <p className="mt-1 text-xs text-[#DC3545]">{errors.email.message}</p>}
          </div>

          <div>
            <label htmlFor="reg-password" className="block text-xs font-medium text-[#171717]">
              Password
            </label>
            <input
              id="reg-password"
              type="password"
              placeholder="Minimum 6 characters"
              {...register('password')}
              className="mt-1.5 w-full rounded-lg border border-[#DCDCD5] px-3 py-2 text-sm focus:border-[#F04438] focus:outline-none"
            />
            {errors.password && <p className="mt-1 text-xs text-[#DC3545]">{errors.password.message}</p>}
          </div>

          {selectedRole === 'CUSTOMER' && (
            <div>
              <label htmlFor="phone" className="block text-xs font-medium text-[#171717]">
                Phone (optional)
              </label>
              <input
                id="phone"
                type="tel"
                placeholder="+91 98765 43210"
                {...register('phone')}
                className="mt-1.5 w-full rounded-lg border border-[#DCDCD5] px-3 py-2 text-sm focus:border-[#F04438] focus:outline-none"
              />
            </div>
          )}

          {selectedRole === 'RESTAURANT' && (
            <div className="grid grid-cols-2 gap-3">
              <div>
                <label htmlFor="latitude" className="block text-xs font-medium text-[#171717]">
                  Pickup Latitude
                </label>
                <input
                  id="latitude"
                  type="text"
                  {...register('latitude')}
                  className="mt-1.5 w-full rounded-lg border border-[#DCDCD5] px-3 py-2 text-sm font-mono focus:border-[#F04438] focus:outline-none"
                />
                {errors.latitude && <p className="mt-1 text-xs text-[#DC3545]">{errors.latitude.message}</p>}
              </div>
              <div>
                <label htmlFor="longitude" className="block text-xs font-medium text-[#171717]">
                  Pickup Longitude
                </label>
                <input
                  id="longitude"
                  type="text"
                  {...register('longitude')}
                  className="mt-1.5 w-full rounded-lg border border-[#DCDCD5] px-3 py-2 text-sm font-mono focus:border-[#F04438] focus:outline-none"
                />
                {errors.longitude && <p className="mt-1 text-xs text-[#DC3545]">{errors.longitude.message}</p>}
              </div>
            </div>
          )}

          {selectedRole === 'RIDER' && (
            <div>
              <label htmlFor="capacity" className="block text-xs font-medium text-[#171717]">
                Carrying capacity (1–10 concurrent orders)
              </label>
              <input
                id="capacity"
                type="number"
                min={1}
                max={10}
                {...register('capacity')}
                className="mt-1.5 w-full rounded-lg border border-[#DCDCD5] px-3 py-2 text-sm focus:border-[#F04438] focus:outline-none"
              />
            </div>
          )}

          <Button type="submit" size="lg" loading={isSubmitting} className="w-full">
            Create account
          </Button>
        </form>

        <p className="mt-5 text-center text-xs text-[#777777]">
          Already have an account?{' '}
          <Link to="/login" className="font-medium text-[#F04438] hover:text-[#C92A24]">
            Sign in
          </Link>
        </p>
      </div>
    </div>
  );
}
