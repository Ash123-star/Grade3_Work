-- 客户兑现流水：每笔记录兑现日期、金额与订单号；期次余额仍须满足 已兑现 + 待兑现 = 额度。
CREATE TABLE customer_member_redemptions (
    id text PRIMARY KEY,
    company_id text NOT NULL,
    customer_id text NOT NULL,
    period_id text NOT NULL,
    redeemed_on date NOT NULL,
    amount numeric(20,2) NOT NULL CHECK (amount > 0),
    order_no text NOT NULL CHECK (btrim(order_no) <> ''),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (company_id, order_no),
    FOREIGN KEY (company_id, customer_id) REFERENCES customers(company_id, id) ON DELETE CASCADE,
    FOREIGN KEY (company_id, period_id) REFERENCES customer_member_periods(company_id, id) ON DELETE CASCADE
);
CREATE INDEX customer_member_redemptions_period ON customer_member_redemptions(company_id, customer_id, redeemed_on DESC, id);

-- 员工个人薪资与版本记录；合同归档时同步当前薪资，历史版本保持不可变。
CREATE TABLE employee_salaries (
    company_id text NOT NULL REFERENCES companies(id),
    employee_id text NOT NULL,
    monthly_salary numeric(12,2) NOT NULL CHECK (monthly_salary >= 0),
    version integer NOT NULL DEFAULT 1 CHECK (version > 0),
    updated_by text NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (company_id, employee_id),
    FOREIGN KEY (company_id, employee_id) REFERENCES users(company_id, id) ON DELETE CASCADE,
    FOREIGN KEY (company_id, updated_by) REFERENCES users(company_id, id)
);
CREATE TABLE employee_salary_versions (
    company_id text NOT NULL,
    employee_id text NOT NULL,
    version integer NOT NULL CHECK (version > 0),
    monthly_salary numeric(12,2) NOT NULL CHECK (monthly_salary >= 0),
    changed_by text NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT now(),
    reason text NOT NULL DEFAULT '',
    PRIMARY KEY (company_id, employee_id, version),
    FOREIGN KEY (company_id, employee_id) REFERENCES users(company_id, id) ON DELETE CASCADE,
    FOREIGN KEY (company_id, changed_by) REFERENCES users(company_id, id)
);
ALTER TABLE employee_contracts ADD COLUMN monthly_salary numeric(12,2)
    CHECK (monthly_salary IS NULL OR monthly_salary >= 0);
