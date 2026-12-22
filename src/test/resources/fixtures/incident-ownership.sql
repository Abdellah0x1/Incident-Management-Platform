update services set owner_team_id = 201 where id = 301;
update services set owner_team_id = 202 where id = 302;
insert into service_support_teams (service_id, team_id) values (301, 203);
