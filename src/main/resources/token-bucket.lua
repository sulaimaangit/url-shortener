-- Takes one token from a client's bucket. Redis runs a script without letting anything else
-- in between, so two app instances can never both take the last token.
--
-- KEYS[1] the bucket    ARGV[1] its size    ARGV[2] tokens added per second
-- Returns {1 if allowed or 0, milliseconds until the next token}
local size = tonumber(ARGV[1])
local per_second = tonumber(ARGV[2])

-- Redis's clock, because the clocks of the app instances may disagree.
local time = redis.call('TIME')
local now = tonumber(time[1]) + tonumber(time[2]) / 1000000

local bucket = redis.call('HMGET', KEYS[1], 'tokens', 'at')
local tokens = size   -- a new client starts with a full bucket
if bucket[1] then
  local passed = math.max(0, now - tonumber(bucket[2]))
  tokens = math.min(size, tonumber(bucket[1]) + passed * per_second)
end

if tokens < 1 then
  -- Nothing to save: the refill is worked out from the last time a token was taken.
  return {0, math.ceil((1 - tokens) / per_second * 1000)}
end

redis.call('HSET', KEYS[1], 'tokens', string.format('%.6f', tokens - 1), 'at', string.format('%.6f', now))
-- By then the bucket is full again, which is the same as having no bucket.
redis.call('PEXPIRE', KEYS[1], math.ceil(size / per_second * 1000) + 1000)
return {1, 0}
