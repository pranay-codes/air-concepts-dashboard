import { Button } from "../ui/Action";
import "./newRequestButton.css";

export function NewRequestButton({ onClick }: { onClick(): void }) {
  return (
    <Button variant="primary" className="new-request-button" onClick={onClick}>
      <span aria-hidden="true">+</span> New Request
    </Button>
  );
}
