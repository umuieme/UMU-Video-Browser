---
name: ship
description: Push the develop branch and create or update the pull request into main for Video Web Browser.
disable-model-invocation: true
---

Use the **shipper** subagent to push the `develop` branch and create or update the pull
request from `develop` into `main`.

Extra notes from Umesh for the PR (may be empty): $ARGUMENTS
Pass these notes to the shipper to include in the PR body under "## Notes".

When the shipper finishes, show Umesh the PR URL, the milestones included, and anything it
stopped on. Don't merge the PR or do anything else after that.
