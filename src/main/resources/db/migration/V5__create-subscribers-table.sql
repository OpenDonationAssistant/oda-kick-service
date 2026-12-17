create table if not exists subscribers (
    id varchar(255) not null primary key,
    recipient_id varchar(255) not null,
    kick_user_id varchar(64) not null,
    username varchar(255) not null,
    expires_at timestamptz not null,
    updated_at timestamptz not null
);

create index if not exists subscribers_recipient_kick_user_idx
    on subscribers (recipient_id, kick_user_id);
