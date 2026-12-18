-- Edo-Scanner: puente en internet entre el teléfono y el PC.
-- Pega todo este archivo en Supabase > SQL Editor y pulsa "Run". Se puede ejecutar más de una vez.

-- 1) Tabla de elementos. Cada vinculación teléfono-PC es un "canal": un código secreto largo
--    que solo conocen el PC (lo muestra en el QR) y el teléfono (lo escanea).
create table if not exists public.edo_items (
  id         uuid primary key default gen_random_uuid(),
  channel    text not null,
  origin     text not null check (origin in ('phone', 'pc')),
  kind       text not null check (kind in ('text', 'file')),
  name       text not null default '',
  body       text not null default '',
  mime       text not null default 'text/plain',
  size       bigint not null default 0,
  path       text not null default '',
  created_at timestamptz not null default now()
);
create index if not exists edo_items_channel on public.edo_items (channel, created_at desc);

-- Nadie puede leer la tabla directamente: solo a través de las funciones de abajo, que exigen el canal.
alter table public.edo_items enable row level security;
revoke all on public.edo_items from anon, authenticated;

create or replace function public.edo_list(p_channel text)
returns setof public.edo_items language sql security definer set search_path = public as $$
  select * from public.edo_items
  where channel = p_channel and length(p_channel) >= 32
    and created_at > now() - interval '7 days'
  order by created_at desc limit 200;
$$;

create or replace function public.edo_add(p_channel text, p_origin text, p_kind text, p_name text,
  p_body text, p_mime text, p_size bigint, p_path text)
returns public.edo_items language plpgsql security definer set search_path = public as $$
declare r public.edo_items;
begin
  if length(p_channel) < 32 then raise exception 'canal inválido'; end if;
  if length(p_body) > 200000 then raise exception 'texto demasiado largo'; end if;
  insert into public.edo_items(channel, origin, kind, name, body, mime, size, path)
  values (p_channel, p_origin, p_kind, left(p_name, 200), coalesce(p_body, ''), left(p_mime, 100), p_size, left(p_path, 300))
  returning * into r;
  -- limpieza: borra lo que tenga más de 7 días
  delete from public.edo_items where created_at < now() - interval '7 days';
  return r;
end $$;

create or replace function public.edo_delete(p_channel text, p_id uuid)
returns void language sql security definer set search_path = public as $$
  delete from public.edo_items where channel = p_channel and id = p_id;
$$;

grant execute on function public.edo_list(text) to anon;
grant execute on function public.edo_add(text, text, text, text, text, text, bigint, text) to anon;
grant execute on function public.edo_delete(text, uuid) to anon;

-- 2) Espacio para archivos (fotos, PDF…). Máximo 50 MB por archivo.
--    Los archivos se guardan en <canal>/<id>/<nombre>: solo quien conoce el canal sabe la dirección.
insert into storage.buckets (id, name, public, file_size_limit)
values ('edo', 'edo', true, 52428800)
on conflict (id) do update set public = true, file_size_limit = 52428800;

drop policy if exists "edo subir" on storage.objects;
create policy "edo subir" on storage.objects for insert to anon
  with check (bucket_id = 'edo' and length(split_part(name, '/', 1)) >= 32);
