import { isSkinType, type SkinPhotoPrediction, type SkinType } from "@/types";

const MODEL_URL = "https://serverless.roboflow.com/skin-types/1";

function record(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

export async function classifyWithRoboflow(
  photo: Uint8Array,
  apiKey: string,
  signal: AbortSignal,
): Promise<SkinPhotoPrediction> {
  const response = await fetch(MODEL_URL, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${apiKey}`,
      "Content-Type": "application/x-www-form-urlencoded",
    },
    body: Buffer.from(photo).toString("base64"),
    cache: "no-store",
    redirect: "error",
    signal: AbortSignal.any([signal, AbortSignal.timeout(20_000)]),
  });
  if (!response.ok) throw new Error("Roboflow inference failed");

  const body: unknown = await response.json();
  if (
    !record(body) ||
    !record(body.predictions) ||
    !Array.isArray(body.predicted_classes)
  ) {
    throw new Error("Unexpected Roboflow classification response");
  }

  const labels: unknown[] = body.predicted_classes;
  if (labels.length !== 1 || !isSkinType(labels[0]))
    return { status: "inconclusive" };

  const scores: Partial<Record<SkinType, number>> = {};
  for (const [label, result] of Object.entries(body.predictions)) {
    if (!isSkinType(label) || !record(result)) continue;
    const score = result.confidence;
    if (
      typeof score === "number" &&
      Number.isFinite(score) &&
      score >= 0 &&
      score <= 1
    ) {
      scores[label] = score;
    }
  }
  if (scores[labels[0]] === undefined)
    throw new Error("Missing selected Roboflow class score");
  return { status: "ready", prediction: labels[0], scores };
}
