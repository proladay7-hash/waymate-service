-- Everything lives in the schema "notification". There are no foreign keys to accounts: those belong to
-- waymate-service, and one service must never depend on the tables of another.
CREATE TABLE notifications (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id       uuid        NOT NULL,
    title         text,
    content       text,
    type          text,
    sender_id     uuid,
    sender_name   text,
    sender_avatar text,
    reference_id  text,
    metadata_json text,
    is_read       boolean     NOT NULL DEFAULT false,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    is_deleted    boolean     NOT NULL DEFAULT false
);
CREATE INDEX notifications_user_newest ON notifications (user_id, created_at DESC);
CREATE INDEX notifications_user_unread ON notifications (user_id) WHERE NOT is_read;

CREATE TABLE device_tokens (
    token      text PRIMARY KEY,
    user_id    uuid        NOT NULL,
    platform   text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    is_deleted boolean     NOT NULL DEFAULT false
);
CREATE INDEX device_tokens_user ON device_tokens (user_id);

CREATE TABLE processed_events (
    event_id   uuid PRIMARY KEY,
    handled_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX processed_events_handled_at ON processed_events (handled_at);

-- Takes over what waymate-service stored before this service existed. A database of its own has no such tables.
DO $$
BEGIN
    IF to_regclass('public.notifications') IS NOT NULL THEN
        INSERT INTO notifications (id, user_id, title, content, type, sender_id, sender_name, sender_avatar,
                                   reference_id, metadata_json, is_read, created_at, updated_at, is_deleted)
        SELECT id, user_id, title, content, type, sender_id, sender_name, sender_avatar,
               reference_id, metadata_json, is_read, created_at, updated_at, is_deleted
        FROM public.notifications;
    END IF;
    IF to_regclass('public.device_tokens') IS NOT NULL THEN
        INSERT INTO device_tokens (token, user_id, platform, created_at, updated_at, is_deleted)
        SELECT token, user_id, platform, created_at, updated_at, is_deleted
        FROM public.device_tokens;
    END IF;
END $$;
