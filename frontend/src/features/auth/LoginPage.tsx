import { DeliveryDemo } from './DeliveryDemo';
import React, { useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Radio, ShieldCheck, Zap, AlertCircle } from 'lucide-react';
import { authApi } from '@/lib/api/endpoints';
import { useQuery } from '@tanstack/react-query';
import { API_BASE_URL, extractErrorMessage } from '@/lib/api/client';
import { roleHomePath, useAuth } from '@/lib/auth/AuthContext';
import { BrandWordmark } from '@/components/layout/AppShell';
import { Button } from '@/components/ui/Button';

const loginSchema = z.object({
  email: z.string().email('Enter a valid email address'),
  password: z.string().min(1, 'Password is required'),
});

type LoginFormValues = z.infer<typeof loginSchema>;

function ApiHealth() {
  const health = useQuery({
    queryKey: ['public-health'],
    retry: false,
    staleTime: 30_000,
    queryFn: async ({ signal }) => {
      const start = performance.now();
      const response = await fetch(`${API_BASE_URL}/actuator/health`, { signal, cache: 'no-store' });
      if (!response.ok || (await response.json()).status !== 'UP') throw new Error('Health check failed');
      return Math.round(performance.now() - start);
    },
  });

  return (
    <div className="flex flex-wrap items-center gap-x-5 gap-y-2 text-xs font-medium">
      <button type="button" onClick={() => health.refetch()} disabled={health.isFetching}
        className="flex items-center gap-2 text-[#555]" title="Check API health again">
        <span className={`h-2 w-2 rounded-full ${health.isFetching ? 'bg-gray-400' : health.isError ? 'bg-amber-500' : 'bg-emerald-600'}`} />
        {health.isFetching ? 'Checking API…' : health.isError ? 'Retry API check' : `API online · ${health.data} ms`}
      </button>
      <a href={`${API_BASE_URL}/docs`} className="underline underline-offset-4">Explore API docs</a>
      <a href={`${API_BASE_URL}/v3/api-docs`} className="underline underline-offset-4">OpenAPI JSON</a>
    </div>
  );
}

export function LoginPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const { setSessionFromAuth, sessionExpired, clearExpiredFlag } = useAuth();
  const [apiError, setApiError] = useState<string | null>(null);

  const showExpiredBanner = sessionExpired || searchParams.get('expired') === 'true';

  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<LoginFormValues>({
    resolver: zodResolver(loginSchema),
  });

  const onSubmit = async (values: LoginFormValues) => {
    setApiError(null);
    clearExpiredFlag();
    try {
      const auth = await authApi.login(values);
      setSessionFromAuth(auth);
      navigate(roleHomePath(auth.role), { replace: true });
    } catch (err) {
      setApiError(extractErrorMessage(err));
    }
  };

  return (
    <div className="flex min-h-screen flex-col-reverse lg:grid bg-[#F8F8F6] lg:grid-cols-2">
      {/* Left Brand Panel */}
      <div className="flex flex-col justify-between border-b border-[#E6E6E1] bg-white p-8 lg:border-r lg:border-b-0 lg:p-14">
        <BrandWordmark />

        <div className="my-8 max-w-md">
          <p className="text-xs font-semibold tracking-widest text-[#F04438] uppercase">
            Real-Time Dispatch Infrastructure
          </p>
          <h1 className="mt-3 text-3xl font-bold tracking-tight text-[#171717] sm:text-4xl">
            Every order. Every rider. Live.
          </h1>
          <p className="mt-4 text-sm leading-relaxed text-[#666666]">
            Follow an order from the kitchen to the doorstep. See who accepted it, where the rider
            is now and when the delivery should arrive.
          </p>

          <section aria-label="Production load test" className="mt-6 rounded-xl border border-[#E6E6E1] bg-[#FAFAF8] p-4">
            <div className="flex flex-wrap items-center justify-between gap-1 text-xs">
              <span className="font-semibold text-[#171717]">Production load test</span>
              <time dateTime="2026-12-25" className="text-[#666]">25 Dec 2026</time>
            </div>
            <dl className="my-3 grid grid-cols-3 gap-2 border-y border-[#E6E6E1] py-3">
              {[['300/300', 'Assigned'], ['100', 'Riders'], ['3.392 s', 'p95 acceptance']].map(([value, label]) => (
                <div key={label} className="flex flex-col-reverse justify-end">
                  <dt className="text-xs text-[#555]">{label}</dt>
                  <dd className="text-lg font-semibold tabular-nums tracking-tight text-[#171717] sm:text-xl">{value}</dd>
                </div>
              ))}
            </dl>
            <details className="text-xs leading-relaxed text-[#525252]">
              <summary className="cursor-pointer font-medium text-[#13714C]">Zero duplicate accepts or capacity violations</summary>
              <p className="mt-2">Simulated riders accepted all orders in 94.94 seconds. Each carried three orders.
                Customer records matched every acceptance. For 95% of orders, the time from requesting READY
                to receiving acceptance was at most 3.392 seconds, including polling.</p>
            </details>
          </section>

          <div className="mt-6 space-y-4">
            <div className="flex items-start gap-3">
              <Zap className="mt-0.5 h-4 w-4 shrink-0 text-[#F04438]" />
              <div>
                <p className="text-xs font-semibold text-[#171717]">Nearest-rider dispatch</p>
                <p className="text-xs text-[#777777]">Riders have 30 seconds to accept before the next offer goes out.</p>
              </div>
            </div>
            <div className="flex items-start gap-3">
              <Radio className="mt-0.5 h-4 w-4 shrink-0 text-[#16A36A]" />
              <div>
                <p className="text-xs font-semibold text-[#171717]">Live SSE telemetry & ETA</p>
                <p className="text-xs text-[#777777]">Real-time rider coordinates pushed over Redis Pub/Sub.</p>
              </div>
            </div>
            <div className="flex items-start gap-3">
              <ShieldCheck className="mt-0.5 h-4 w-4 shrink-0 text-[#171717]" />
              <div>
                <p className="text-xs font-semibold text-[#171717]">Grounded AI support & verified payments</p>
                <p className="text-xs text-[#777777]">HMAC-verified webhooks and database-grounded tool calling.</p>
              </div>
            </div>
          </div>
        </div>

        <ApiHealth />
      </div>

      {/* Right Auth Form */}
      <div className="flex items-center justify-center p-6 lg:p-12">
        <div className="w-full max-w-sm rounded-2xl border border-[#E6E6E1] bg-white p-7 shadow-xs">
          <h2 className="text-lg font-semibold tracking-tight text-[#171717]">Sign in to your workspace</h2>
          <p className="mt-1 text-xs text-[#777777]">
            You will be routed automatically to your Customer, Restaurant, Rider, or Operations view.
          </p>

          <DeliveryDemo />
          {showExpiredBanner && (
            <div
              role="alert"
              className="mt-4 flex items-center gap-2 rounded-lg border border-[#FDE68A] bg-[#FFFBEB] px-3 py-2.5 text-xs text-[#92400E]"
            >
              <AlertCircle className="h-4 w-4 shrink-0" />
              <span>Your session expired. Please sign in again.</span>
            </div>
          )}

          {apiError && (
            <div
              role="alert"
              className="mt-4 flex items-center gap-2 rounded-lg border border-[#FECACA] bg-[#FEF2F2] px-3 py-2.5 text-xs text-[#991B1B]"
            >
              <AlertCircle className="h-4 w-4 shrink-0" />
              <span>{apiError}</span>
            </div>
          )}

          <form onSubmit={handleSubmit(onSubmit)} className="mt-6 space-y-4" noValidate>
            <div>
              <label htmlFor="email" className="block text-xs font-medium text-[#171717]">
                Email address
              </label>
              <input
                id="email"
                type="email"
                autoComplete="email"
                placeholder="you@example.com"
                {...register('email')}
                className="mt-1.5 w-full rounded-lg border border-[#DCDCD5] bg-white px-3 py-2 text-sm text-[#171717] placeholder:text-[#A3A39E] focus:border-[#F04438] focus:outline-none focus:ring-2 focus:ring-[#F04438]/15"
              />
              {errors.email && <p className="mt-1 text-xs text-[#DC3545]">{errors.email.message}</p>}
            </div>

            <div>
              <label htmlFor="password" className="block text-xs font-medium text-[#171717]">
                Password
              </label>
              <input
                id="password"
                type="password"
                autoComplete="current-password"
                placeholder="Enter your password"
                {...register('password')}
                className="mt-1.5 w-full rounded-lg border border-[#DCDCD5] bg-white px-3 py-2 text-sm text-[#171717] placeholder:text-[#A3A39E] focus:border-[#F04438] focus:outline-none focus:ring-2 focus:ring-[#F04438]/15"
              />
              {errors.password && <p className="mt-1 text-xs text-[#DC3545]">{errors.password.message}</p>}
            </div>

            {isSubmitting && (
              <p role="status" className="text-xs text-[#555]">
                Signing in… The first request after a restart can take a few seconds.
              </p>
            )}
            <Button type="submit" size="lg" loading={isSubmitting} className="w-full">
              Sign in
            </Button>
          </form>

          <p className="mt-5 text-center text-xs text-[#777777]">
            Need a new account?{' '}
            <Link to="/register" className="font-medium text-[#F04438] hover:text-[#C92A24]">
              Create account
            </Link>
          </p>
        </div>
      </div>
    </div>
  );
}
