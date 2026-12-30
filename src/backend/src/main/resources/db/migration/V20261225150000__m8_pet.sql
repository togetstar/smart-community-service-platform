-- Stage labels and rewards are versioned. Change the default only for new pets.
CREATE TABLE growth_rule (
    rule_version VARCHAR(64) PRIMARY KEY,
    daily_growth BIGINT NOT NULL CHECK (daily_growth > 0),
    description VARCHAR(500) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE growth_stage (
    rule_version VARCHAR(64) NOT NULL,
    stage_order INT NOT NULL CHECK (stage_order >= 0),
    name VARCHAR(64) NOT NULL,
    minimum_growth BIGINT NOT NULL CHECK (minimum_growth >= 0),
    PRIMARY KEY (rule_version, stage_order),
    UNIQUE (rule_version, minimum_growth),
    FOREIGN KEY (rule_version) REFERENCES growth_rule(rule_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE pet (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL UNIQUE,
    growth_value BIGINT NOT NULL DEFAULT 0 CHECK (growth_value >= 0),
    rule_version VARCHAR(64) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    FOREIGN KEY (user_id) REFERENCES user_account(id),
    FOREIGN KEY (rule_version) REFERENCES growth_rule(rule_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE check_in_record (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    pet_id BIGINT NOT NULL,
    business_date DATE NOT NULL,
    growth_delta BIGINT NOT NULL CHECK (growth_delta > 0),
    rule_version VARCHAR(64) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT uq_pet_day UNIQUE (pet_id, business_date),
    FOREIGN KEY (pet_id) REFERENCES pet(id),
    FOREIGN KEY (rule_version) REFERENCES growth_rule(rule_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO growth_rule(rule_version,daily_growth,description)
VALUES ('demo-1',5,'每天首次签到增加 5 点成长值。达到 10 点进入成长期，20 点进入成熟期。成熟后仍可继续积累。');
INSERT INTO growth_stage(rule_version,stage_order,name,minimum_growth)
VALUES ('demo-1',0,'幼年',0), ('demo-1',1,'成长',10), ('demo-1',2,'成熟',20);
