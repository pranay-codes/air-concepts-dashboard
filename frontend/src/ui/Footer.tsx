import { Link } from "./Action";

export function Footer() {
  const year = new Intl.DateTimeFormat("en-NZ", {
    year: "numeric",
    timeZone: "Pacific/Auckland",
  }).format(new Date());
  return (
    <footer className="app-footer">
      © {year} Built by{" "}
      <Link href="https://insyte-tech.com" target="_blank" rel="noopener noreferrer">
        Insyte Technologies Limited
      </Link>
    </footer>
  );
}
