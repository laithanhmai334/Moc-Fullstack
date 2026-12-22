CREATE UNIQUE INDEX staff_unique_citizen ON staff_profile(citizen_id);
CREATE UNIQUE INDEX staff_unique_tax ON staff_profile((replace(tax_code,'-','')));
