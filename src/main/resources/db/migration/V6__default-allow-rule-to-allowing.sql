alter table reward
  alter column allow_rule set default '{"mode":"all","roles":[],"users":[],"excludedUsers":[]}'::jsonb;

update reward
  set allow_rule = '{"mode":"all","roles":[],"users":[],"excludedUsers":[]}'::jsonb
  where allow_rule is null;

alter table reward
  alter column allow_rule set not null;
