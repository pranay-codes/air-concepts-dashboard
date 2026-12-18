import "./newRequestButton.css";

export function NewRequestButton({ onClick }: { onClick(): void }) {
  return (
    <button type="button" className="primary new-request-button" onClick={onClick}>
      <span aria-hidden="true">+</span> New Request
    </button>
  );
}
