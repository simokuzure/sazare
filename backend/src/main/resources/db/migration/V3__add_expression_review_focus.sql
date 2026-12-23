-- 复习重点区分“错误”与“表达”：表达类不对应系统错误类型，只记录用户想掌握的说法。
alter table user_error_types
    add column focus_type varchar(16) not null default 'ERROR',
    add column original_expression text null,
    alter column error_type_id drop not null;

-- 旧的自定义复习卡片借用了“不自然表达”分类，实际内容是用户希望掌握的表达，统一转为表达类。
update user_error_types
set focus_type = 'EXPRESSION',
    error_type_id = null,
    description = null
where description = '用户自定义复习重点。'
  and error_type_id in (select id from error_types where code = 'UNNATURAL_EXPRESSION');

alter table user_error_types
    add constraint ck_user_error_types_focus_type check (
        (focus_type = 'ERROR' and error_type_id is not null)
        or (focus_type = 'EXPRESSION' and error_type_id is null)
    );

-- error_type_id 为空时 uq_user_error_types_user_type_name 不生效，表达类单独保证名称唯一。
create unique index uq_user_error_types_user_expression_name
    on user_error_types (user_id, learning_mode, name)
    where status = 'ACTIVE' and focus_type = 'EXPRESSION';

comment on table user_error_types is '用户复习重点表：错误类对应系统错误类型，表达类记录希望掌握的说法';
comment on column user_error_types.error_type_id is '二级错误类型ID，对应 error_types.id，由代码维护有效性；表达类为空';
comment on column user_error_types.name is '用户定义的复习重点名称';
comment on column user_error_types.description is '复习重点说明';
comment on column user_error_types.focus_type is '复习重点类型：ERROR=错误，EXPRESSION=表达';
comment on column user_error_types.original_expression is '表达类：用户原来的说法，复习时写回它不算通过';
