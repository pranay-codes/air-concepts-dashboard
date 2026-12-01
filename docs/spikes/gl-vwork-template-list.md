# Spike: list vWork job templates

Date: 1 December 2026. Status: partial (documentation only).

## Question and method

Can the dashboard list saved templates and specify the owning group when creating a templated job? Reviewed official vWork documentation; no provider account was contacted.

## Findings

- [List All Templates](https://apidocs.vworkapp.com/v5/templates/list-all-templates) documents `GET /v5/templates.xml`. Results are paged and include each template's `id`, `template_name` and `group_ids`. Deleted templates are included only when requested. Gzip support is required.
- [Jobs and Groups](https://apidocs.vworkapp.com/v5-templated-jobs/jobs-and-groups) documents `group_ids` in the templated-job creation XML.
- [Templated Jobs](https://apidocs.vworkapp.com/v5-templated-jobs) documents creation from a saved template ID or name and inheritance of template configuration.
- The [existing creation spike](gl-vwork-job-create.md) records unresolved account-specific price, customer and retry behaviour. Documentation does not verify the actual account response, template pricing, or the result of assigning groups on creation.

## Decision

Use the documented paged list as the basis for a template picker and the documented group field for creation, subject to the task specification and existing live-creation safeguards. Verify actual account behaviour separately before enabling live creation.
