# Shashwat Launcher Private Control Repository

This repository is for private operational configuration and redacted summaries.
Do not store:

- Supabase service-role or secret keys
- Database passwords
- Android signing passwords or keystores
- Personal user identities
- Raw IP addresses or precise location data
- Raw message, contact, or notification contents

## Structure

- `config/update.json`
- `config/maintenance.json`
- `config/feature-flags.json`
- `summaries/daily/YYYY-MM-DD.json`
- `summaries/monthly/YYYY-MM.json`
- `backups/config-history/`
- `backups/admin-audit/`

## Recommended repository settings

- Create this as a private GitHub repository.
- Limit repository collaborators to owner/admin accounts.
- Enable secret scanning and push protection.
- Require pull request review for configuration changes.
- Rotate any GitHub token immediately if it is exposed.
