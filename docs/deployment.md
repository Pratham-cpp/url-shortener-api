# Deployment on free plans

Limits below were read from the providers' own pages on 25 December 2026. Check them again before
relying on them.

| Part | Provider | What matters on the free plan |
|---|---|---|
| API | [Render](https://render.com/docs/free) | 512 MB RAM, 0.1 CPU, 750 hours a month. **Sleeps after 15 minutes without traffic and needs about a minute to wake up** |
| PostgreSQL | [Neon](https://neon.com/pricing) | 1 GB storage and 100 compute hours a month per project. Sleeps after 5 idle minutes |
| Redis | [Upstash](https://upstash.com/pricing/redis) | 500,000 commands a month, 250 MB, one database |
| Questions (AI) | [Google Gemini](https://ai.google.dev/gemini-api/docs/pricing) | Free for some models, with daily limits [shown in AI Studio](https://aistudio.google.com/rate-limit). Google may use the questions, and does not allow the free plan for users in the EEA, Switzerland or the UK |
| UI | [Vercel](https://vercel.com/docs/plans/hobby) | 100 GB transfer and 1 million requests a month, not for commercial use |

The sleeping API is the biggest drawback for a URL shortener: the first visitor after a quiet spell
waits about a minute for the redirect. While it sleeps, scheduled jobs do not run either. The daily
rollup is written to catch up at the next start.

At 0.1 CPU, Java itself also starts slowly, so expect more than Render's one minute.

## Steps

1. **Neon:** create a project. Use the **direct** connection details, not the pooled ones, because
   Flyway needs a normal session. Turn `postgresql://user:pass@host/db` into
   `DATABASE_URL=jdbc:postgresql://host/db?sslmode=require` with user and password in their own variables.
2. **Upstash:** create a Redis database and copy the `rediss://` URL.
3. **Render:** New > Blueprint, choose this repository, and fill in the values it asks for.
   `BASE_URL` is the address Render gives you, so set it after the first deploy.
4. **Deploy hook:** copy it from the Render service's settings, then store it in GitHub:
   `gh secret set RENDER_DEPLOY_HOOK_URL`. From now on, every push to `main` deploys once its tests pass.
5. **UI:** follow the README of `url-shortener-ui`, then set `UI_ORIGIN` here to its address.

## Turn on questions (optional)

Questions need two things: a database user that can only read, and a Gemini key.

**1. Database user.** Deploy first, because migration V6 creates the permissions. Then open Neon's **SQL Editor** and run
this with a long random password of your own:

```sql
CREATE ROLE analytics_app LOGIN PASSWORD 'your-long-random-password' IN ROLE analytics_reader;
```

Do not use Neon's "Add role" button. Roles made there [join `neon_superuser`](https://neon.com/docs/manage/roles), which
may read every table and ignores row level security. A role made with SQL only gets what it is given.

In Render, set `ANALYTICS_DATABASE_USER=analytics_app` and `ANALYTICS_DATABASE_PASSWORD`.

**2. Gemini key.** Create a key in [Google AI Studio](https://aistudio.google.com/api-keys) in a project
**without a billing account**, so that it can never cost anything. Add it in Render as `GEMINI_API_KEY`, by hand:
Render does not ask for new values when a Blueprint that already exists changes.

## Check TRUSTED_PROXIES

Rate limits per IP depend on it. Too low, and all visitors share one limit. Too high, and callers can
fake their address. Send a request with a made-up header, `curl -H "X-Forwarded-For: 1.1.1.1" ...`, and
temporarily log the `X-Forwarded-For` value the application receives. Count the entries from the right
up to and including your own address: that is the number.
