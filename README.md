# URL shortener

Short links with aliases, expiry and click counts. Two copies of the app run behind Nginx and share one rate limit through Redis. Everything keeps working when Redis is down, except the limit.

```mermaid
flowchart LR
    client[Browser] --> nginx[Nginx]
    nginx --> a[App 1] & b[App 2]
    a & b -->|"1. take a token<br>2. look up the link"| redis[(Redis)]
    a & b -->|"3. if Redis does not know it,<br>clicks once a second"| db[(PostgreSQL)]
```

## Run it

You need Docker with about 1 GB of free memory. Copy `.env.example` to `.env` and change the password, then:

```
docker compose up -d --build --wait
```

Create a link and open http://localhost:8080/hello. In PowerShell 5.1, use Git Bash for the command.

```
curl -X POST http://localhost:8080/api/links -H "Content-Type: application/json" \
  -d '{"url": "https://example.com", "alias": "hello", "expiresAt": "2030-01-01T00:00:00Z"}'
```

`alias` and `expiresAt` are optional.

| Request | Answer |
|---|---|
| `POST /api/links` | 201 with the short link, 409 if the alias is taken, 400 if the address is not allowed |
| `GET /{code}` | 302 to the address, 404 if unknown, 410 if expired |
| `GET /api/links/{code}` | Details and the number of clicks |
| Anything, too often | 429 with `Retry-After` in seconds |

## Rate limit

Each client address has a bucket of tokens in Redis. A request takes one, and tokens come back at a steady rate. This allows short bursts and still caps the average.

| | At once | Then |
|---|---|---|
| Creating links | 10 | one every 2 seconds |
| Everything else | 100 | 50 a second |

Reading and updating the bucket is one [Lua script](src/main/resources/token-bucket.lua). Redis runs it without letting anything in between, so two app instances can never both take the last token.

## When Redis is down

| | What happens |
|---|---|
| Redirects | Work, from PostgreSQL |
| New links | Work |
| Rate limit | **Off** until Redis is back. Refusing everyone would turn a small problem into a full outage. |
| Speed | The first requests wait up to 0.25 s. After that, requests skip Redis, and a check in the background looks for it once a second. |

The background check is there because of a bug I found by stopping the Redis container. Requests used to check for themselves. That included looking up the host name `redis`, which no longer existed, and every redirect took 4 to 5 seconds. The tests had missed it, because their Redis was on `localhost`.

## Which addresses are allowed

Only `http` and `https`. It is a list of what is allowed, because a list of dangerous schemes such as `javascript:` or `data:` always misses one. Also refused: addresses with a user name (`https://bank.example@evil.example` opens `evil.example`), links back to this service, and anything over 2,048 characters.

The service never opens the addresses itself, so a link to an internal address cannot be used to reach into the network.

## Design decisions

- **302 and `no-store` instead of 301.** Browsers remember a 301 for good, so clicks would not be counted and expired links would still work.
- **Random codes.** Counting up would let anyone walk through all links. With 7 characters there are about 3.5 trillion codes.
- **The database decides who gets an alias.** It is the primary key. Checking first and saving after would let two people get the same one.
- **"No such link" is cached too,** for 30 seconds, so guessing codes does not load the database. Creating a link replaces that note, so a new alias works right away.
- **The cache cannot be stale.** Links never change, and the expiry is stored with the address and checked on every redirect.
- **Clicks are saved once a second.** Saving each one would make every redirect wait for a write, and a popular link would become a queue for one row.
- **Redis's clock, not the app's.** The clocks of two instances can differ, which would hand out extra tokens.
- **Nginx replaces `X-Forwarded-For`.** Adding to it would let a client invent addresses and get a new limit for each.

## Tests

```
./mvnw test          # needs Docker, starts a real PostgreSQL and Redis
bash load/run.sh     # about 4 minutes, prints the numbers below
```

One test starts a second copy of the app and sends 200 requests to both at once, with a limit of 20. Another freezes Redis and then stops it, while redirects have to keep working.

## Measured

On a Windows 11 PC with Docker limited to 10 GB and 14 CPUs. The load generator runs on the same machine, so treat these as a comparison, not as a capacity figure. Each run lasts 20 seconds over 1,000 links, with the rate limiter on but out of reach.

**A steady 1,000 redirects a second**

| | Median | 95% under | 99% under | Failed |
|---|---|---|---|---|
| With cache | 1.6 ms | 3.4 ms | 6.7 ms | 0 of 20,001 |
| Without cache | 2.4 ms | 4.6 ms | 12.0 ms | 0 of 20,001 |
| Redis stopped halfway | 1.8 ms | 4.3 ms | 11.7 ms | 0 of 20,001 |
| Redis down | 1.1 ms | 2.1 ms | 3.4 ms | 0 of 20,001 |

**As fast as 100 users can**

| | Redirects a second | Median | 95% under | Failed |
|---|---|---|---|---|
| With cache | 7,798 | 10.7 ms | 26.9 ms | 0 of 156,018 |
| Without cache | 5,614 | 14.1 ms | 40.1 ms | 0 of 112,368 |

**What this says:** the cache allows 39% more redirects, but it is not what makes a single one fast. PostgreSQL finds a link by its key in about a millisecond. The fastest row is the one *without* Redis, because it skips the limiter and the cache lookup. The cache earns its place under heavy load, by keeping reads away from the database.

**The limit across both instances:** one client sent 5,005 requests in 10 seconds, each with a different made-up `X-Forwarded-For`. 599 got through, and the limit allows at most 650.

## Limits

- Everything runs on one machine, with one Redis, one database and one Nginx. Losing the database stops redirects for links that are not cached.
- Clients behind the same address share a limit. An IPv6 user has many addresses, and gets a limit for each.
- With Docker Desktop, all requests from this computer seem to come from one address.
- A crash loses up to a second of clicks. A normal stop loses none.
- Nobody has to log in to create a link, and links are not checked against lists of harmful sites. A public service needs both.
- Addresses with letters outside ASCII must be sent in encoded form.
