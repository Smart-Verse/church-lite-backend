-- Restore detached rows only along an unambiguous, connected path from a root.
WITH RECURSIVE unique_accounts AS (
    SELECT code_tree
    FROM plan_account
    WHERE code_tree ~ '^[0-9]+([.][0-9]+)*$'
    GROUP BY code_tree
    HAVING count(*) = 1
), account_tree AS (
    SELECT account.id, account.code_tree, account.financial_nature, NULL::uuid AS parent_id
    FROM plan_account account
    JOIN unique_accounts candidate USING (code_tree)
    WHERE account.parent_code IS NULL AND account.code_tree ~ '^[0-9]+$'

    UNION ALL

    SELECT child.id, child.code_tree, child.financial_nature, parent.id
    FROM account_tree parent
    JOIN plan_account child ON regexp_replace(child.code_tree, '[.][0-9]+$', '') = parent.code_tree
        AND child.code_tree <> parent.code_tree
        AND child.financial_nature = parent.financial_nature
        AND (child.parent_code IS NULL OR child.parent_code = parent.id)
    JOIN unique_accounts candidate ON candidate.code_tree = child.code_tree
)
UPDATE plan_account account
SET parent_code = tree.parent_id
FROM account_tree tree
WHERE account.id = tree.id AND account.parent_code IS NULL AND tree.parent_id IS NOT NULL;

WITH RECURSIVE unique_centers AS (
    SELECT code_tree
    FROM cost_center
    WHERE code_tree ~ '^[0-9]+([.][0-9]+)*$'
    GROUP BY code_tree
    HAVING count(*) = 1
), center_tree AS (
    SELECT center.id, center.code_tree, NULL::uuid AS parent_id
    FROM cost_center center
    JOIN unique_centers candidate USING (code_tree)
    WHERE center.parent_code IS NULL AND center.code_tree ~ '^[0-9]+$'

    UNION ALL

    SELECT child.id, child.code_tree, parent.id
    FROM center_tree parent
    JOIN cost_center child ON regexp_replace(child.code_tree, '[.][0-9]+$', '') = parent.code_tree
        AND child.code_tree <> parent.code_tree
        AND (child.parent_code IS NULL OR child.parent_code = parent.id)
    JOIN unique_centers candidate ON candidate.code_tree = child.code_tree
)
UPDATE cost_center center
SET parent_code = tree.parent_id
FROM center_tree tree
WHERE center.id = tree.id AND center.parent_code IS NULL AND tree.parent_id IS NOT NULL;
