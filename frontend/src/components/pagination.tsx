"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { api } from "@/lib/api";

type Page<T> = { items: T[]; nextCursor: string | null };

export function usePaged<T>(path: string | undefined, revision: number) {
  const request = useRef<AbortController | null>(null);
  const [state, setState] = useState({
    path,
    items: [] as T[],
    nextCursor: null as string | null,
    loading: !!path,
    error: "",
  });
  const load = useCallback(
    async (cursor: string | null) => {
      request.current?.abort();
      const controller = new AbortController();
      request.current = controller;
      setState((old) => ({
        path,
        items: cursor ? old.items : [],
        nextCursor: cursor,
        loading: !!path,
        error: "",
      }));
      if (!path) return;
      try {
        const page = await api<Page<T>>(
          `${path}${path.includes("?") ? "&" : "?"}limit=20${cursor ? `&cursor=${encodeURIComponent(cursor)}` : ""}`,
          "GET",
          undefined,
          controller.signal,
        );
        if (!controller.signal.aborted)
          setState((old) => ({
            path,
            items: cursor ? [...old.items, ...page.items] : page.items,
            nextCursor: page.nextCursor,
            loading: false,
            error: "",
          }));
      } catch (error) {
        if (!controller.signal.aborted)
          setState((old) => ({
            ...old,
            loading: false,
            error: (error as Error).message,
          }));
      }
    },
    [path],
  );
  useEffect(() => {
    void load(null);
    return () => request.current?.abort();
  }, [load, revision]);
  const current =
    state.path === path
      ? state
      : {
          items: [] as T[],
          nextCursor: null,
          loading: !!path,
          error: "",
        };
  return { ...current, more: () => void load(current.nextCursor) };
}

export function Pagination({
  page,
}: {
  page: {
    loading: boolean;
    error: string;
    nextCursor: string | null;
    more: () => void;
  };
}) {
  return (
    <div className="pagination" aria-live="polite">
      {page.error && <p role="alert">{page.error}</p>}
      {(page.loading || page.error || page.nextCursor) && (
        <button
          className="secondary"
          disabled={page.loading}
          onClick={page.more}
        >
          {page.loading ? "正在加载…" : page.error ? "重试" : "加载更多"}
        </button>
      )}
    </div>
  );
}
