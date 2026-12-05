import type { Metadata } from "next";
import { AuthGate } from "@/components/layout/AuthGate";
import { CustomerAccount } from "@/features/account/CustomerAccount";

export const metadata: Metadata = { title: "Tài khoản của tôi | Mộc" };

export default function AccountPage() {
  return (
    <main>
      <h1>Tài khoản của tôi</h1>
      <AuthGate>
        <CustomerAccount />
      </AuthGate>
    </main>
  );
}
