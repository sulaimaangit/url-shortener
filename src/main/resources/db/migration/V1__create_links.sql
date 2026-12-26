create table links (
    code       varchar(32) primary key,
    url        text        not null,
    created_at timestamptz not null default now(),
    expires_at timestamptz,
    clicks     bigint      not null default 0
);
