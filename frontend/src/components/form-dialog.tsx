"use client";
import { useEffect, useRef, useState } from "react";
import { X, LoaderCircle } from "lucide-react";
import { ApiError } from "@/lib/api";
export type Field = {
  name: string;
  label: string;
  value?: string;
  type?:
    | "text"
    | "email"
    | "password"
    | "date"
    | "textarea"
    | "select"
    | "checkbox";
  required?: boolean;
  options?: { value: string; label: string }[];
  hint?: string;
  maxLength?: number;
};
export type DialogConfig = {
  title: string;
  description?: string;
  fields: Field[];
  submit?: string;
  action: (values: Record<string, string>, key: string) => Promise<unknown>;
  onSuccess?: (result: unknown) => void;
  latest?: () => Promise<unknown>;
  rebase?: (latest: unknown) => void;
};
export function FormDialog({
  config,
  close,
  changed,
}: {
  config: DialogConfig;
  close: () => void;
  changed: () => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [values, setValues] = useState<Record<string, string>>(() =>
    Object.fromEntries(config.fields.map((f) => [f.name, f.value ?? ""])),
  );
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<Error | null>(null);
  const [latest, setLatest] = useState<unknown>();
  const key = useRef("");
  const lastBody = useRef("");
  useEffect(() => {
    const el = dialog.current!;
    el.showModal();
    return () => el.close();
  }, []);
  return (
    <dialog
      ref={dialog}
      onCancel={(e) => {
        if (busy) e.preventDefault();
        else close();
      }}
      aria-labelledby="dialog-title"
    >
      <form
        onSubmit={async (e) => {
          e.preventDefault();
          setBusy(true);
          setError(null);
          const body = JSON.stringify(values);
          if (lastBody.current !== body || !key.current) {
            key.current = crypto.randomUUID();
            lastBody.current = body;
          }
          try {
            const result = await config.action(values, key.current);
            config.onSuccess?.(result);
            changed();
            close();
          } catch (err) {
            setError(err as Error);
          } finally {
            setBusy(false);
          }
        }}
      >
        <div className="dialog-heading">
          <h2 id="dialog-title">{config.title}</h2>
          <button
            type="button"
            className="icon-button"
            aria-label="关闭"
            disabled={busy}
            onClick={close}
          >
            <X size={20} />
          </button>
        </div>
        {config.description && <p className="muted">{config.description}</p>}
        <div className="form-fields">
          {config.fields.map((field) => (
            <label
              key={field.name}
              className={field.type === "checkbox" ? "checkbox-label" : ""}
            >
              {field.type !== "checkbox" && (
                <span>
                  {field.label}
                  {field.required && (
                    <b className="required" aria-hidden="true">
                      {" "}
                      *
                    </b>
                  )}
                </span>
              )}
              {field.type === "textarea" ? (
                <textarea
                  aria-label={field.label}
                  rows={4}
                  value={values[field.name]}
                  required={field.required}
                  maxLength={field.maxLength ?? 10000}
                  onChange={(e) =>
                    setValues({ ...values, [field.name]: e.target.value })
                  }
                />
              ) : field.type === "select" ? (
                <select
                  aria-label={field.label}
                  value={values[field.name]}
                  required={field.required}
                  onChange={(e) =>
                    setValues({ ...values, [field.name]: e.target.value })
                  }
                >
                  <option value="">请选择</option>
                  {field.options?.map((o) => (
                    <option key={o.value} value={o.value}>
                      {o.label}
                    </option>
                  ))}
                </select>
              ) : field.type === "checkbox" ? (
                <>
                  <input
                    aria-label={field.label}
                    type="checkbox"
                    checked={values[field.name] === "true"}
                    required={field.required}
                    onChange={(e) =>
                      setValues({
                        ...values,
                        [field.name]: String(e.target.checked),
                      })
                    }
                  />
                  {field.label}
                </>
              ) : (
                <input
                  aria-label={field.label}
                  type={field.type ?? "text"}
                  value={values[field.name]}
                  required={field.required}
                  maxLength={field.maxLength ?? 150}
                  onChange={(e) =>
                    setValues({ ...values, [field.name]: e.target.value })
                  }
                />
              )}
              {field.hint && <small>{field.hint}</small>}
              {error instanceof ApiError && error.fieldErrors[field.name] && (
                <small className="field-error">
                  {error.fieldErrors[field.name]}
                </small>
              )}
            </label>
          ))}
        </div>
        {error && (
          <div className="error" role="alert">
            {error.message}
            {error instanceof ApiError && error.status === 409 && (
              <p>草稿已保留，请先核对服务器最新内容。</p>
            )}
            {config.latest && (
              <button
                type="button"
                className="text-button"
                onClick={async () => {
                  try {
                    setLatest(await config.latest!());
                  } catch (e) {
                    setError(e as Error);
                  }
                }}
              >
                查看最新内容
              </button>
            )}
          </div>
        )}
        {latest !== undefined && (
          <details open className="latest">
            <summary>服务器最新内容</summary>
            <pre>{JSON.stringify(latest, null, 2)}</pre>
            {config.rebase && (
              <button
                type="button"
                className="secondary small"
                onClick={() => {
                  config.rebase!(latest);
                  setError(null);
                  key.current = "";
                  setLatest(undefined);
                }}
              >
                已核对，保留草稿并采用最新版本
              </button>
            )}
          </details>
        )}
        <div className="dialog-actions">
          <button
            type="button"
            className="secondary"
            disabled={busy}
            onClick={close}
          >
            取消
          </button>
          <button disabled={busy}>
            {busy && <LoaderCircle className="spin" size={16} />}
            {busy ? "正在提交" : (config.submit ?? "保存")}
          </button>
        </div>
      </form>
    </dialog>
  );
}
