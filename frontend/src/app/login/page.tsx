import { AuthForm } from "@/features/auth/AuthForm";
import { loginReturnTo } from "@/lib/login-navigation";
export default async function Page({ searchParams }: PageProps<"/login">) {
  const { next, mode } = await searchParams;
  return (
    <main>
      <AuthForm key={mode === "register" ? "register" : "login"} returnTo={loginReturnTo(next)} startInRegisterMode={mode === "register"} />
    </main>
  );
}
