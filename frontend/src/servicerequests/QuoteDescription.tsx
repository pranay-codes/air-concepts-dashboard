import { Button } from "../ui/Action";
import { useId, useLayoutEffect, useRef, useState } from "react";

/** QUI-07: what a linked quote is for, shortened to a few lines until asked for. */
export function QuoteDescription({
  text,
  quoteNumber,
}: {
  /** Null or absent when the quote has not been read from Xero since descriptions were kept. */
  text: string | null | undefined;
  quoteNumber: string;
}) {
  const id = useId();
  const paragraph = useRef<HTMLParagraphElement>(null);
  const [expanded, setExpanded] = useState(false);
  const [clipped, setClipped] = useState(false);
  useLayoutEffect(() => {
    const element = paragraph.current;
    if (!element || expanded) return;
    const measure = () => setClipped(element.scrollHeight > element.clientHeight + 1);
    measure();
    if (typeof ResizeObserver !== "function") return;
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, [text, expanded]);

  if (!text)
    return (
      <p className="supporting">
        {text === "" ? "No description provided." : "Description not yet synced from Xero."}
      </p>
    );
  return (
    <div className="request-quote-description">
      <p
        id={id}
        ref={paragraph}
        className={expanded ? "request-text" : "request-text request-text-clamped"}
      >
        {text}
      </p>
      {clipped ? (
        <Button
          type="button"
          variant="text"
          aria-expanded={expanded}
          aria-controls={id}
          onClick={() => setExpanded(!expanded)}
        >
          {expanded ? "Show less" : "Show more"}
          <span className="visually-hidden"> of the description for quote {quoteNumber}</span>
        </Button>
      ) : null}
    </div>
  );
}
