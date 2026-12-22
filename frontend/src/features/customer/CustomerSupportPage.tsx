import React, { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Send, ShieldCheck, Wrench } from 'lucide-react';
import { ordersApi, supportApi } from '@/lib/api/endpoints';
import { extractErrorMessage } from '@/lib/api/client';
import { shortId } from '@/lib/utils';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { Badge } from '@/components/ui/Badge';
import { EmptyState, ErrorBanner } from '@/components/feedback/FeedbackStates';
import type { SupportAskResponse } from '@/types/api';

const QUICK_PROMPTS = [
  'Where is my order?',
  'Why is my order late?',
  'When can I expect delivery?',
  'Has my rider picked up my order?',
];

interface Exchange {
  question: string;
  response: SupportAskResponse;
}

export function CustomerSupportPage() {
  const [searchParams] = useSearchParams();
  const initialOrderId = searchParams.get('orderId') ?? '';

  const ordersQuery = useQuery({
    queryKey: ['orders', 'customer'],
    queryFn: () => ordersApi.list(),
  });

  const [selectedOrderId, setSelectedOrderId] = useState(initialOrderId);
  const [question, setQuestion] = useState('');
  const [exchanges, setExchanges] = useState<Exchange[]>([]);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const effectiveOrderId = selectedOrderId || ordersQuery.data?.[0]?.id || '';

  const askMutation = useMutation({
    mutationFn: async (q: string) => {
      if (!effectiveOrderId) throw new Error('Select an order before asking support.');
      return { q, res: await supportApi.ask(effectiveOrderId, q) };
    },
    onSuccess: ({ q, res }) => {
      setExchanges((prev) => [...prev, { question: q, response: res }]);
      setQuestion('');
      setErrorMsg(null);
    },
    onError: (err) => {
      setErrorMsg(extractErrorMessage(err));
    },
  });

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = question.trim();
    if (!trimmed || askMutation.isPending) return;
    askMutation.mutate(trimmed);
  };

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <div>
        <h2 className="text-xl font-semibold tracking-tight text-[#171717]">Grounded AI Support</h2>
        <p className="mt-0.5 text-xs text-[#777777]">
          Powered by <code className="font-mono">POST /api/support/ask</code> using verified backend tool calls
          (<code className="font-mono">getOrderStatus</code>, <code className="font-mono">getRiderLocation</code>,{' '}
          <code className="font-mono">getOrderETA</code>, <code className="font-mono">classifyDelayReason</code>).
        </p>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>Select Order</CardTitle>
          <Badge tone="green">
            <ShieldCheck className="h-3 w-3" /> Zero Fabricated Status
          </Badge>
        </CardHeader>
        <CardContent className="space-y-4">
          {(ordersQuery.data ?? []).length === 0 ? (
            <p className="text-xs text-[#777777]">
              You have no orders yet. Place an order first to ask live support questions.
            </p>
          ) : (
            <select
              aria-label="Select order for support"
              value={effectiveOrderId}
              onChange={(e) => setSelectedOrderId(e.target.value)}
              className="w-full rounded-lg border border-[#DCDCD5] bg-white px-3 py-2 text-sm"
            >
              {(ordersQuery.data ?? []).map((o) => (
                <option key={o.id} value={o.id}>
                  Order #{shortId(o.id)} — {o.status} (Payment: {o.payment_status})
                </option>
              ))}
            </select>
          )}

          <div className="flex flex-wrap gap-2">
            {QUICK_PROMPTS.map((prompt) => (
              <button
                key={prompt}
                type="button"
                disabled={!effectiveOrderId || askMutation.isPending}
                onClick={() => askMutation.mutate(prompt)}
                className="rounded-full border border-[#E6E6E1] bg-[#FAFAF8] px-3 py-1.5 text-xs font-medium text-[#333333] hover:border-[#F04438]/40 hover:bg-[#FEF2F2] hover:text-[#C92A24] disabled:opacity-40 cursor-pointer"
              >
                {prompt}
              </button>
            ))}
          </div>
        </CardContent>
      </Card>

      {errorMsg && <ErrorBanner message={errorMsg} />}

      {/* Conversation Thread (strictly real backend exchanges only) */}
      <div className="space-y-4">
        {exchanges.length === 0 ? (
          <EmptyState
            title="Ask a question about your order"
            description="Every answer is retrieved live from PostgreSQL & Redis via backend tools. No mock conversation is preloaded."
          />
        ) : (
          exchanges.map((ex, idx) => (
            <Card key={idx}>
              <CardContent className="space-y-3">
                <div className="rounded-lg bg-[#F8F8F6] px-3.5 py-2.5 text-xs font-medium text-[#171717]">
                  You: {ex.question}
                </div>
                <div className="space-y-2.5 text-sm leading-relaxed text-[#171717]">
                  <p>{ex.response.answer}</p>
                  <div className="flex flex-wrap items-center gap-1.5 pt-1">
                    <Badge tone={ex.response.source === 'llm' ? 'ink' : 'neutral'}>
                      {ex.response.source === 'llm' ? 'Groq · verified order data' : 'Verified order data'}
                    </Badge>
                    {ex.response.tools_called.map((tool) => (
                      <Badge key={tool} tone="neutral">
                        <Wrench className="h-2.5 w-2.5" /> {tool}
                      </Badge>
                    ))}
                  </div>
                  {ex.response.delay_classification && (
                    <div className="rounded-lg border border-[#E6E6E1] bg-[#FAFAF8] p-3 text-xs">
                      <p className="font-semibold text-[#171717]">
                        Delay Classification: {ex.response.delay_classification.category}
                      </p>
                      <p className="mt-0.5 text-[#555555]">{ex.response.delay_classification.summary}</p>
                    </div>
                  )}
                </div>
              </CardContent>
            </Card>
          ))
        )}
      </div>

      <form onSubmit={handleSubmit} className="flex gap-2">
        <input
          type="text"
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          placeholder="Ask about status, rider location, ETA, or delay reason…"
          disabled={!effectiveOrderId || askMutation.isPending}
          className="flex-1 rounded-xl border border-[#DCDCD5] bg-white px-4 py-2.5 text-sm focus:border-[#F04438] focus:outline-none"
        />
        <Button type="submit" loading={askMutation.isPending} disabled={!effectiveOrderId || !question.trim()}>
          <Send className="h-4 w-4" />
          Ask
        </Button>
      </form>
    </div>
  );
}
