"use client";

import Link from "next/link";
import { type FormEvent, useEffect, useRef, useState } from "react";
import { useStore } from "@/providers/StoreProvider";
import type { SkinPhotoPrediction } from "@/types";
import {
  type Answers,
  type Assessment,
  assessSkin,
  options,
  questionnaireType,
  questions,
  skinLabels,
  skinObservations,
} from "./assessment";
import { requestPhoto } from "./photo-request";
import { type PhotoDraft, SkinPhoto } from "./SkinPhoto";
import { SkinProductSuggestions } from "./SkinProductSuggestions";
import styles from "./skin-assessment.module.css";

function Evidence() {
  return (
    <details className={styles.evidence}>
      <summary>Cơ sở khoa học</summary>
      <p>
        Lượng bã nhờn thay đổi giữa các vùng trên mặt và theo mùa. Bảng hỏi ghi
        nhận độ bóng nhờn riêng ở vùng chữ T và hai má.{" "}
        <a href="https://doi.org/10.1111/j.1600-0846.2005.00119.x">
          Youn và cộng sự (2005)
        </a>
      </p>
      <p>
        Một nghiên cứu ở người có mụn ghi nhận cảm giác khô, căng và độ bóng
        nhờn giúp phân biệt các nhóm da do người tham gia tự mô tả.{" "}
        <a href="https://doi.org/10.1111/srt.12030">Choi và cộng sự (2013)</a>
      </p>
      <p>
        Câu trả lời tự quan sát có liên hệ với lượng bã nhờn đo được, nhưng mối
        liên hệ này còn hạn chế. Bảng hỏi và cách đối chiếu ảnh của Mộc chưa
        được kiểm chứng trên người dùng Việt Nam.{" "}
        <a href="https://doi.org/10.1111/jocd.15820">Cho và cộng sự (2023)</a>
      </p>
    </details>
  );
}

const photoNotes = {
  supports: "Ảnh cho thấy xu hướng tương tự.",
  differs:
    "Dấu hiệu trong ảnh khác với câu trả lời. Hãy quan sát thêm vài ngày rồi thử lại.",
  unclear: "Ảnh chưa cho thấy dấu hiệu rõ. Kết quả dựa trên bảng hỏi.",
  unavailable: "Chưa phân tích được ảnh. Kết quả dựa trên bảng hỏi.",
  skipped: null,
} satisfies Record<
  Extract<Assessment, { skin: string }>["photo"],
  string | null
>;

export function SkinAssessment() {
  const { user } = useStore();
  const [step, setStep] = useState<"questions" | "photo">("questions");
  const [answers, setAnswers] = useState<Answers>({});
  const [photo, setPhoto] = useState<PhotoDraft | null>(null);
  const [includePhoto, setIncludePhoto] = useState(false);
  const [photoWorking, setPhotoWorking] = useState(false);
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<Assessment | null>(null);
  const request = useRef<AbortController | null>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const stepHeading = useRef<HTMLHeadingElement>(null);
  const focusStep = useRef(false);
  const answered = Object.keys(answers).length;

  useEffect(() => () => request.current?.abort(), []);
  useEffect(() => {
    if (result) heading.current?.focus();
  }, [result]);
  useEffect(() => {
    if (focusStep.current) {
      stepHeading.current?.focus();
      focusStep.current = false;
    }
  }, [step]);

  function choosePhoto(next: PhotoDraft | null) {
    setPhoto(next);
    setIncludePhoto(false);
    setResult(null);
  }

  function backToQuestions() {
    choosePhoto(null);
    setPhotoWorking(false);
    focusStep.current = true;
    setStep("questions");
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (answered !== questions.length || request.current || photoWorking)
      return;

    const candidate = questionnaireType(answers);
    if (step === "questions") {
      if (candidate) {
        focusStep.current = true;
        setStep("photo");
      } else {
        setResult(assessSkin(null));
      }
      return;
    }

    if (!candidate || !includePhoto || photo?.status !== "ready") {
      setResult(assessSkin(candidate));
      return;
    }

    const controller = new AbortController();
    request.current = controller;
    setResult(null);
    setBusy(true);
    try {
      const image = await requestPhoto<SkinPhotoPrediction>(
        "classify",
        photo.blob,
        controller.signal,
        candidate,
      );
      if (controller.signal.aborted) return;

      if (image.status === "ready") {
        setResult(assessSkin(candidate, image.prediction));
      } else if (image.status === "inconclusive") {
        setResult(assessSkin(candidate, "inconclusive"));
      } else {
        setPhoto({ blob: photo.blob, status: image.status });
        setIncludePhoto(false);
        setResult(assessSkin(candidate, "unavailable"));
      }
    } catch {
      if (!controller.signal.aborted) {
        setResult(assessSkin(candidate, "unavailable"));
      }
    } finally {
      if (!controller.signal.aborted) {
        request.current = null;
        setBusy(false);
      }
    }
  }

  return (
    <main className={styles.page}>
      <div className={styles.intro}>
        <div>
          <h1>Tìm hiểu làn da của bạn</h1>
          <p>
            Trả lời bốn câu hỏi về da trước, sau đó chọn có thêm ảnh khuôn mặt
            hay không.
          </p>
        </div>
        {user?.role !== "SHIPPER" && (
          <Link className={styles.profileLink} href="/profile">
            Mở hồ sơ da
          </Link>
        )}
      </div>

      <form className={styles.assessmentForm} onSubmit={submit}>
        <p className={styles.stepLabel}>
          Bước {step === "questions" ? "1" : "2"}/2
        </p>
        {step === "questions" ? (
          <section
            className={styles.panel}
            aria-labelledby="skin-questions-heading"
          >
            <h2 id="skin-questions-heading" ref={stepHeading} tabIndex={-1}>
              Bảng hỏi về da
            </h2>
            <p>
              Nghĩ về những ngày sinh hoạt bình thường trong 2 tuần qua. Với hai
              câu về độ bóng nhờn, nhớ lại lúc da không đổ mồ hôi, không trang
              điểm và không có lớp dưỡng gây bóng.
            </p>
            <div className={styles.questions}>
              {questions.map((question) => (
                <fieldset key={question.id}>
                  <legend>{question.text}</legend>
                  <div className={styles.options}>
                    {options.map((option) => (
                      <label key={option.value} className={styles.option}>
                        <input
                          type="radio"
                          name={question.id}
                          value={option.value}
                          checked={answers[question.id] === option.value}
                          required
                          onChange={() => {
                            setAnswers((current) => ({
                              ...current,
                              [question.id]: option.value,
                            }));
                            setResult(null);
                          }}
                        />
                        <span>{option.text}</span>
                      </label>
                    ))}
                  </div>
                </fieldset>
              ))}
            </div>
          </section>
        ) : (
          <SkinPhoto
            headingRef={stepHeading}
            photo={photo}
            onPhoto={choosePhoto}
            onWorking={setPhotoWorking}
            disabled={busy}
          >
            {photo?.status === "ready" && (
              <label className={styles.consent}>
                <input
                  type="checkbox"
                  checked={includePhoto}
                  disabled={busy}
                  onChange={(event) => {
                    setIncludePhoto(event.target.checked);
                    setResult(null);
                  }}
                />
                <span>Đồng ý gửi ảnh cho dịch vụ bên ngoài để phân tích</span>
              </label>
            )}
          </SkinPhoto>
        )}

        <div className={styles.submit}>
          {step === "questions" ? (
            <p className={styles.small} role="status">
              Đã trả lời {answered}/{questions.length} câu
            </p>
          ) : (
            <button
              type="button"
              className="chip"
              onClick={backToQuestions}
              disabled={busy}
            >
              Sửa câu trả lời
            </button>
          )}
          {busy && (
            <p className={styles.small} role="status">
              Đang phân tích ảnh…
            </p>
          )}
          <button
            type="submit"
            className="primary"
            disabled={busy || photoWorking}
          >
            {step === "questions"
              ? "Tiếp tục"
              : includePhoto
                ? "Phân tích ảnh và xem kết quả"
                : "Xem kết quả"}
          </button>
        </div>
      </form>

      {result && (
        <section
          className={styles.result}
          aria-labelledby="skin-result-heading"
        >
          <h2 id="skin-result-heading" ref={heading} tabIndex={-1}>
            {result.skin
              ? `Xu hướng ${skinLabels[result.skin].toLocaleLowerCase("vi")}`
              : "Chưa rõ xu hướng da"}
          </h2>
          {result.skin ? (
            <>
              <p>{skinObservations[result.skin]}</p>
              {photoNotes[result.photo] && <p>{photoNotes[result.photo]}</p>}
            </>
          ) : (
            <p>
              Hãy quan sát độ bóng nhờn, cảm giác căng và vảy khô ở những thời
              điểm tương tự trong vài ngày rồi thử lại. Mộc cần xu hướng rõ từ
              bảng hỏi để đối chiếu với ảnh.
            </p>
          )}
          <p className={styles.small}>
            Kết quả tham khảo khi chọn cách chăm sóc da.
          </p>
        </section>
      )}

      {result?.skin && (
        <SkinProductSuggestions key={result.skin} skin={result.skin} />
      )}

      <Evidence />
    </main>
  );
}
