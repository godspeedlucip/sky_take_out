-- Auto-generated post-check SQL for run tag: k6_1774697358698

-- 1) Duplicate order numbers in this run
select number, count(*) as c
from orders
where remark = 'k6_1774697358698'
group by number
having c > 1;

-- 2) Payment state consistency check in this run
select id, number, status, pay_status, checkout_time
from orders
where remark = 'k6_1774697358698'
  and ((pay_status = 1 and status < 2) or (pay_status = 0 and status >= 2));

-- 3) Potential oversell check (requires stock baseline table prepared before test)
-- baseline table example: k6_stock_baseline(sku_key varchar(64), baseline_stock bigint, run_tag varchar(64))
-- sku_key pattern: dish:{id} or setmeal:{id}
select b.sku_key, b.baseline_stock, ifnull(s.sold_qty,0) sold_qty, (b.baseline_stock - ifnull(s.sold_qty,0)) as remain
from k6_stock_baseline b
left join (
  select
    case when od.dish_id is not null then concat('dish:', od.dish_id)
         when od.setmeal_id is not null then concat('setmeal:', od.setmeal_id)
         else 'unknown' end as sku_key,
    sum(od.number) as sold_qty
  from order_detail od
  join orders o on o.id = od.order_id
  where o.remark = 'k6_1774697358698'
  group by sku_key
) s on s.sku_key = b.sku_key
where b.run_tag = 'k6_1774697358698'
  and (b.baseline_stock - ifnull(s.sold_qty,0)) < 0;
