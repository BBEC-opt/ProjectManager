import type { Metadata } from "next";
import "./globals.css";
export const metadata: Metadata = {
  title: "序 · 项目协作",
  description: "让团队、目标和责任清晰有序。",
};
export default function RootLayout({
  children,
}: Readonly<{ children: React.ReactNode }>) {
  return (
    <html lang="zh-CN">
      <body>{children}</body>
    </html>
  );
}
