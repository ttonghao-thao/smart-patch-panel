-- Keep the existing effective purpose for every consumer and track explicit instance choices.
alter table ports add column purpose_overridden boolean not null default false;
