/** DEF-085/DEF-086: what went wrong with a vWork job, and what the user should do about it. */
const messages: Record<string, string> = {
  SITE_ADDRESS_INVALID:
    "No vWork job yet: the site address is missing or is not a physical address. Correct the service request's site address, or create the job and enter it.",
  DETAILS_INCOMPLETE:
    "No vWork job yet: some job details or setup are missing. Create the job to see what is needed.",
  TEMPLATE_UNAVAILABLE:
    "No vWork job yet: the vWork template could not be read. Check the vWork connection, then create the job.",
  ASSET_FAILED:
    "No vWork job yet: the site asset could not be checked or created in vWork. Retry the job.",
  STEP_ADDRESSES_NOT_SET:
    "The vWork job was created, but its template is missing one of the steps En Route, Arrived on Site or Completed Job. Add the site address to the job in vWork and rename the template steps.",
};

export const vworkJobIssueText = (code: string | null | undefined): string | null =>
  code ? (messages[code] ?? null) : null;
