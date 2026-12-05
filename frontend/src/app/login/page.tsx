import { AuthForm } from "@/features/auth/AuthForm";
export default async function Page({ searchParams }: PageProps<"/login">) {
  const { next, mode } = await searchParams;
  const returnTo = typeof next === "string" &&
    /^\/(?:cart|profile|guest-order\/[1-9]\d{0,18}|orders(?:\/\d+)?|shipper|admin(?:\/(?:deliveries|returns|orders\/\d+))?)$/.test(next)
    ? next
    : undefined;
  return (
    <main>
      <AuthForm key={mode === "register" ? "register" : "login"} returnTo={returnTo} startInRegisterMode={mode === "register"} />
    </main>
  );
}
