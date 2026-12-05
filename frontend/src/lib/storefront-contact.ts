function publicUrl(value: string | undefined, allowedHosts: string[]) {
  if (!value) return undefined;
  try {
    const url = new URL(value.trim());
    if (
      url.protocol === "https:" &&
      allowedHosts.includes(url.hostname) &&
      !url.username &&
      !url.password &&
      !url.port
    ) {
      return url;
    }
  } catch {
    return undefined;
  }
}

export const storefrontSocials = [
  {
    label: "Facebook",
    href: publicUrl(process.env.NEXT_PUBLIC_MOC_FACEBOOK_URL, [
      "facebook.com",
      "www.facebook.com",
      "fb.com",
      "fb.me",
    ])?.href,
  },
  {
    label: "Zalo",
    href: publicUrl(process.env.NEXT_PUBLIC_MOC_ZALO_URL, [
      "zalo.me",
      "www.zalo.me",
      "oa.zalo.me",
    ])?.href,
  },
  {
    label: "Messenger",
    href: publicUrl(process.env.NEXT_PUBLIC_MOC_MESSENGER_URL, [
      "m.me",
      "messenger.com",
      "www.messenger.com",
    ])?.href,
  },
];

const phoneLabel = process.env.NEXT_PUBLIC_MOC_PHONE?.trim() ?? "";
const phoneNumber = phoneLabel.replace(/[ .()-]/g, "");
export const storefrontPhone = /^\+?\d{7,15}$/.test(phoneNumber)
  ? { label: phoneLabel, href: `tel:${phoneNumber}` }
  : undefined;

const dmca = publicUrl(process.env.NEXT_PUBLIC_MOC_DMCA_URL, [
  "www.dmca.com",
  "dmca.com",
]);
export const dmcaStatusUrl =
  dmca?.pathname.toLowerCase() === "/protection/status.aspx" &&
  dmca.searchParams.get("ID")
    ? dmca.href
    : undefined;
