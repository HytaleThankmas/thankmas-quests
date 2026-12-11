CREATE TABLE quests_player_state (
    player_uuid uuid PRIMARY KEY,
    tracked_quest_id text,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE quests_active (
    player_uuid uuid NOT NULL,
    quest_id text NOT NULL,
    started_at bigint NOT NULL,
    PRIMARY KEY (player_uuid, quest_id)
);

CREATE TABLE quests_objectives (
    player_uuid uuid NOT NULL,
    quest_id text NOT NULL,
    objective_id text NOT NULL,
    current_count integer NOT NULL DEFAULT 0,
    done boolean NOT NULL DEFAULT false,
    PRIMARY KEY (player_uuid, quest_id, objective_id),
    FOREIGN KEY (player_uuid, quest_id) REFERENCES quests_active(player_uuid, quest_id) ON DELETE CASCADE
);

CREATE TABLE quests_completed (
    player_uuid uuid NOT NULL,
    quest_id text NOT NULL,
    completed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (player_uuid, quest_id)
);
