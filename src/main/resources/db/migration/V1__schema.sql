-- WayMate schema. Never edit this file after a release: add V3__..., V4__... instead.
--
-- user ids without a foreign key are intentional: the AI assistant writes messages and has no account.

create table users (
    id            uuid primary key,
    name          text,
    email         text        not null unique check (email = lower(email)),
    password      text,
    avatar        text,
    point         bigint      not null default 0,
    phone_number  text,
    bio           text,
    date_of_birth date,
    role          text        not null default 'USER',
    status        text        not null default 'ACTIVE',
    last_login    timestamptz,
    latitude      double precision,
    longitude     double precision,
    location_updated_at timestamptz,
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    is_deleted    boolean     not null default false
);
create index users_position_idx on users (latitude, longitude);

create table device_tokens (
    token      text primary key,
    user_id    uuid        not null references users on delete cascade,
    platform   text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    is_deleted boolean     not null default false
);
create index device_tokens_user_idx on device_tokens (user_id);

-- Garage ---------------------------------------------------------------------------------------------------

create table vehicles (
    id           uuid primary key,
    user_id      uuid        not null references users on delete cascade,
    name         text,
    capacity     double precision,
    odo          integer,
    date         integer,
    brand        text,
    plate_number text,
    created_at   timestamptz not null default now(),
    updated_at   timestamptz not null default now(),
    is_deleted   boolean     not null default false
);
create index vehicles_user_idx on vehicles (user_id);

create table maintenance_histories (
    id         uuid primary key,
    vehicle_id uuid        not null references vehicles on delete cascade,
    name       text,
    total      double precision,
    location   text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    is_deleted boolean     not null default false
);
create index maintenance_histories_vehicle_idx on maintenance_histories (vehicle_id);

create table maintenances (
    id                     uuid primary key,
    maintenance_history_id uuid        not null references maintenance_histories on delete cascade,
    name                   text,
    price                  double precision,
    created_at             timestamptz not null default now(),
    updated_at             timestamptz not null default now(),
    is_deleted             boolean     not null default false
);
create index maintenances_history_idx on maintenances (maintenance_history_id);

create table shop_gears (
    id                text primary key,
    name              text,
    brand             text,
    category          text,
    vehicle_type      text,
    compatible_models text,
    price_vnd         bigint,
    hp_gain           double precision,
    torque_gain       double precision,
    weight_delta_kg   double precision,
    sound_db          integer,
    sound_profile     text,
    color_hex         text,
    rarity            text,
    description       text,
    description_vie   text,
    created_at        timestamptz not null default now(),
    updated_at        timestamptz not null default now(),
    is_deleted        boolean     not null default false
);

create table vehicle_custom_drafts (
    id                    uuid primary key,
    user_id               uuid        not null references users on delete cascade,
    draft_name            text,
    vehicle_id            text, -- also ids of demo vehicles that only exist in the app
    vehicle_type          text,
    brand                 text,
    model_name            text,
    body_color_hex        text,
    accent_color_hex      text,
    rim_color_hex         text,
    exhaust_gear_id       text,
    exhaust_name          text,
    exhaust_sound_profile text,
    mirror_removed        boolean,
    plate_removed         boolean,
    equipped_gear_ids     text[],
    equipped_gears_json   text,
    total_cost_vnd        bigint,
    total_hp_gain         double precision,
    total_weight_delta_kg double precision,
    notes                 text,
    created_at            timestamptz not null default now(),
    updated_at            timestamptz not null default now(),
    is_deleted            boolean     not null default false
);
create index vehicle_custom_drafts_user_idx on vehicle_custom_drafts (user_id, updated_at desc);

-- Community ------------------------------------------------------------------------------------------------

create table friendships (
    id             uuid primary key,
    user1_id       uuid        not null references users on delete cascade,
    user2_id       uuid        not null references users on delete cascade,
    status         text        not null check (status in ('PENDING', 'ACCEPTED')),
    action_user_id uuid,
    created_at     timestamptz not null default now(),
    updated_at     timestamptz not null default now(),
    is_deleted     boolean     not null default false,
    check (user1_id <> user2_id)
);
-- One friendship per pair, whoever asked first
create unique index friendships_pair_idx on friendships (least(user1_id, user2_id), greatest(user1_id, user2_id));
create index friendships_user1_idx on friendships (user1_id);
create index friendships_user2_idx on friendships (user2_id);

create table posts (
    id            uuid primary key,
    author_id     uuid        not null references users on delete cascade,
    author_name   text,
    author_avatar text,
    content       text,
    media_urls    text[],
    trip_id       text,
    location_name text,
    like_count    bigint      not null default 0,
    comment_count bigint      not null default 0,
    share_count   bigint      not null default 0,
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    is_deleted    boolean     not null default false
);
create index posts_created_idx on posts (created_at desc);
create index posts_author_idx on posts (author_id, created_at desc);

create table post_likes (
    post_id uuid not null references posts on delete cascade,
    user_id uuid not null references users on delete cascade,
    primary key (post_id, user_id)
);
create index post_likes_user_idx on post_likes (user_id);

create table post_comments (
    id                 uuid primary key,
    post_id            uuid        not null references posts on delete cascade,
    author_id          uuid        not null references users on delete cascade,
    author_name        text,
    author_avatar      text,
    content            text,
    parent_id          uuid references post_comments on delete cascade,
    root_comment_id    uuid references post_comments on delete cascade,
    reply_to_user_id   uuid,
    reply_to_user_name text,
    like_count         bigint      not null default 0,
    created_at         timestamptz not null default now(),
    updated_at         timestamptz not null default now(),
    is_deleted         boolean     not null default false
);
create index post_comments_post_idx on post_comments (post_id, created_at);
create index post_comments_parent_idx on post_comments (parent_id);
create index post_comments_root_idx on post_comments (root_comment_id);

create table post_comment_likes (
    comment_id uuid not null references post_comments on delete cascade,
    user_id    uuid not null references users on delete cascade,
    primary key (comment_id, user_id)
);
create index post_comment_likes_user_idx on post_comment_likes (user_id);

create table notifications (
    id            uuid primary key,
    user_id       uuid        not null references users on delete cascade,
    title         text,
    content       text,
    type          text,
    sender_id     uuid,
    sender_name   text,
    sender_avatar text,
    reference_id  text,
    metadata_json text,
    is_read       boolean     not null default false,
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    is_deleted    boolean     not null default false
);
create index notifications_user_idx on notifications (user_id, created_at desc);
create index notifications_unread_idx on notifications (user_id) where not is_read;

create table media_files (
    id                  uuid primary key,
    file_name           text,
    original_file_name  text,
    content_type        text,
    size_bytes          bigint,
    category            text,
    storage_provider    text,
    mega_remote_path    text,
    mega_public_url     text,
    local_path          text,
    uploaded_by_user_id uuid        references users on delete set null,
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),
    is_deleted          boolean     not null default false
);
create index media_files_provider_idx on media_files (storage_provider);
create index media_files_uploader_idx on media_files (uploaded_by_user_id);

-- Chat -----------------------------------------------------------------------------------------------------

create table chat_rooms (
    id                   uuid primary key,
    name                 text,
    type                 text        not null check (type in ('DIRECT', 'GROUP')),
    avatar               text,
    created_by           uuid,
    -- Both user ids in order. Stops two people who write to each other at the same moment from getting two rooms
    direct_key           text unique,
    last_message_content text,
    last_message_sender  text,
    last_message_time    timestamptz,
    created_at           timestamptz not null default now(),
    updated_at           timestamptz not null default now(),
    is_deleted           boolean     not null default false,
    check ((type = 'DIRECT') = (direct_key is not null))
);

create table chat_room_members (
    room_id uuid not null references chat_rooms on delete cascade,
    user_id uuid not null references users on delete cascade,
    primary key (room_id, user_id)
);
create index chat_room_members_user_idx on chat_room_members (user_id);

create table messages (
    id            uuid primary key,
    room_id       uuid        not null references chat_rooms on delete cascade,
    sender_id     uuid,
    sender_name   text,
    sender_avatar text,
    content       text,
    type          text        not null default 'TEXT',
    media_url     text,
    metadata_json text,
    status        text        not null default 'SENT' check (status in ('SENT', 'DELIVERED', 'READ')),
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    is_deleted    boolean     not null default false
);
create index messages_room_idx on messages (room_id, created_at desc);

create table message_reads (
    message_id uuid not null references messages on delete cascade,
    user_id    uuid not null,
    primary key (message_id, user_id)
);

-- Trips, map and road --------------------------------------------------------------------------------------

create table trips (
    id               text primary key,
    title            text        not null,
    title_vie        text,
    author_id        uuid        references users on delete set null, -- null for suggested trips
    rider_name       text,
    rider_avatar     text,
    rider_badge      text,
    rider_badge_vie  text,
    bike_model       text,
    distance_km      double precision,
    avg_velocity_kmh double precision,
    max_velocity_kmh double precision,
    group_size       text,
    duration         text,
    duration_vie     text,
    dates            text,
    category         text,
    cover_image      text,
    likes_count      integer,
    comments_count   integer,
    total_cost_vnd   text,
    total_cost_usd   text,
    description      text,
    description_vie  text,
    google_maps_url  text,
    destination_json text,
    eat_drink_json   text,
    landmarks_json   text,
    lodging_json     text,
    created_at       timestamptz not null default now(),
    updated_at       timestamptz not null default now(),
    is_deleted       boolean     not null default false
);
create index trips_author_idx on trips (author_id);

create table sos_requests (
    id           uuid primary key,
    user_id      uuid             not null references users on delete cascade,
    name         text,
    location     text,
    latitude     double precision not null,
    longitude    double precision not null,
    description  text,
    phone_number text,
    bike_info    text,
    status       text             not null check (status in ('PENDING', 'HELPING', 'RESOLVED', 'CANCELLED')),
    created_at   timestamptz      not null default now(),
    updated_at   timestamptz      not null default now(),
    is_deleted   boolean          not null default false
);
create index sos_requests_user_idx on sos_requests (user_id);
create index sos_requests_created_idx on sos_requests (created_at desc);

create table shared_routes (
    id              text primary key,
    version         bigint           not null,
    author_id       uuid             not null references users on delete cascade,
    author_name     text,
    author_avatar   text,
    name            text             not null,
    description     text,
    vehicle         text             not null,
    distance_meters double precision not null,
    path            text             not null,
    preview         text             not null,
    south           double precision not null,
    west            double precision not null,
    north           double precision not null,
    east            double precision not null,
    follow_count    bigint           not null default 0,
    created_at      timestamptz      not null
);
create index shared_routes_author_idx on shared_routes (author_id, created_at desc);
create index shared_routes_area_idx on shared_routes (south, north);

create table route_follows (
    route_id   text        not null references shared_routes on delete cascade,
    user_id    uuid        not null references users on delete cascade,
    created_at timestamptz not null default now(),
    primary key (route_id, user_id)
);
create index route_follows_user_idx on route_follows (user_id);

create table ride_sessions (
    id              text primary key, -- made by the phone, so that sending a ride again does not store it twice
    user_id         uuid             not null references users on delete cascade,
    vehicle         text             not null,
    started_at      timestamptz      not null,
    ended_at        timestamptz      not null,
    distance_meters double precision not null,
    max_speed_kmh   double precision not null,
    overspeed_count integer          not null,
    path_json       text
);
create index ride_sessions_user_idx on ride_sessions (user_id, started_at desc);

create table traffic_reports (
    id            uuid primary key,
    type          text             not null,
    latitude      double precision not null,
    longitude     double precision not null,
    reporter_id   uuid             not null references users on delete cascade,
    confirmations integer          not null default 0,
    denials       integer          not null default 0,
    created_at    timestamptz      not null,
    expires_at    timestamptz      not null
);
create index traffic_reports_position_idx on traffic_reports (latitude, longitude);
create index traffic_reports_expiry_idx on traffic_reports (expires_at);
create index traffic_reports_reporter_idx on traffic_reports (reporter_id);

create table traffic_report_votes (
    report_id uuid not null references traffic_reports on delete cascade,
    user_id   uuid not null references users on delete cascade,
    primary key (report_id, user_id)
);
create index traffic_report_votes_user_idx on traffic_report_votes (user_id);

-- Premium. Payments outlive the account that made them, so these rows block deleting the user ---------------

create table premium_memberships (
    user_id       uuid primary key references users,
    plan_id       text        not null,
    premium_until timestamptz not null
);

create table subscription_orders (
    code           text primary key,
    user_id        uuid        not null references users,
    plan_id        text        not null,
    amount         bigint      not null check (amount >= 0),
    days           integer     not null check (days > 0),
    status         text        not null check (status in ('PENDING', 'PAID')),
    created_at     timestamptz not null,
    expires_at     timestamptz not null,
    paid_at        timestamptz,
    transaction_id text,
    check ((status = 'PAID') = (paid_at is not null))
);
create index subscription_orders_user_idx on subscription_orders (user_id);
