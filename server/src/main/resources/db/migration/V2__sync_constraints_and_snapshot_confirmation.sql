-- Deduplicate/renumber any pre-existing (note_id, seq) collisions from pre-locking pushes.
WITH dirty_notes AS (
    SELECT note_id
    FROM note_updates
    GROUP BY note_id, seq
    HAVING COUNT(*) > 1
),
renumbered AS (
    SELECT
        id,
        ROW_NUMBER() OVER (PARTITION BY note_id ORDER BY seq ASC, created_at ASC, id ASC) AS new_seq
    FROM note_updates
    WHERE note_id IN (SELECT note_id FROM dirty_notes)
)
UPDATE note_updates u
SET seq = r.new_seq
FROM renumbered r
WHERE u.id = r.id;

-- Enforce monotonic, unique sequence numbers per note.
ALTER TABLE note_updates
    ADD CONSTRAINT note_updates_note_id_seq_unique UNIQUE (note_id, seq);

-- Track explicit snapshot confirmation so abandoned prepare calls are never served.
ALTER TABLE note_snapshots
    ADD COLUMN confirmed_at TIMESTAMPTZ;

UPDATE note_snapshots
SET confirmed_at = created_at
WHERE seq_up_to > 0;
