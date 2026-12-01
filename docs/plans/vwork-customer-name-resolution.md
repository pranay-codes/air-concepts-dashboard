# vWork customer name resolution

Goal: create the requested job by finding its customer by name in vWork, creating the customer when absent and sending the resulting vWork customer ID with the job. The human requested a simple flow and no price checks on 2 December 2026.

Plan: update the customer adapter, job creation service and their tests. Read every customer page and stop on ambiguous or incomplete results. Record the existing operation before making either write and hold an uncertain provider write for review. Retain the existing connection and entity checks. Run backend tests and open a PR; no deployment or live provider calls.

Success: a unique name match creates the job with the existing customer; an absent customer is created before the job; an ambiguous lookup or uncertain customer creation never proceeds to the job. Report documentation-only provider evidence and tests not run. vWork's paginated listing is not a snapshot, and simultaneous creates from other work items or systems may still create duplicate customers; no cross-request customer reservation is included in this simplified change.
