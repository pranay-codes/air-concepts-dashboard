# Listing the vWork workers a job can be assigned to

31 December 2026. Partial: published documentation only, no vWork account was used.

- [List all users](https://apidocs.vworkapp.com/v5/users/list-all-users): `GET /api/v5/users.xml` returns `<users>` with `<user>` entries holding `id`, `name`, `group_ids` and `permissions`.
- vWork documents no active or disabled field and no worker or dispatcher type. `permissions/mobile` is `full` or `none`, and enables the mobile application a worker needs.
- Groups give their members as a comma-separated `user_ids` list ([groups](https://apidocs.vworkapp.com/v5/groups)). The dashboard already uses it to check a worker before assigning a job.
- Paging is not documented for the users call. The general notes say queries return 50 results by default and accept `page` and `per_page`.

## What the dashboard does
"Active worker" means a member of the entity's vWork group whose mobile permission is not `none`. Pages are read only while a full page brings users not seen before. Users without a permissions element are kept.

## To confirm on Test
That the list shows the expected people, that a deactivated user disappears from it, and that a group with more than 50 accounts in vWork is listed in full.
