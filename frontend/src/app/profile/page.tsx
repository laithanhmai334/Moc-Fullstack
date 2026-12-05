import { ProfileForm } from "@/features/profile/ProfileForm";
import { AuthGate } from "@/components/layout/AuthGate";
export default function Page() {
  return (
    <main>
      <AuthGate>
        <ProfileForm />
      </AuthGate>
    </main>
  );
}
