-- ============================================================
-- Phase 1: Built-in simulated e-commerce domain tables (ec_*)
-- 轻量电商模拟域表结构（商品、SKU、订单、订单明细、物流、售后）
-- Follows docs/cn/dev/database.md:
--   id (bigserial), uuid (varchar(32) UUIDv7 no dashes),
--   create_time, update_time (BEFORE UPDATE trigger), is_deleted
-- ============================================================

-- 1. ec_product: simulated e-commerce SPU product
CREATE TABLE IF NOT EXISTS ec_product
(
    id                bigserial primary key,
    uuid              varchar(32)    default ''                not null,
    spu_code          varchar(64)    default ''                not null,
    title             varchar(255)   default ''                not null,
    category          varchar(64)    default ''                not null,
    brand             varchar(64)    default ''                not null,
    price             numeric(12, 2) default 0.00              not null,
    original_price    numeric(12, 2) default 0.00              not null,
    stock             int            default 0                 not null,
    specs             jsonb          default '{}'              not null,
    highlights        text           default ''                not null,
    after_sale_policy jsonb          default '{}'              not null,
    image_url         varchar(512)   default ''                not null,
    status            varchar(32)    default 'ON_SALE'         not null,
    create_time       timestamp      default CURRENT_TIMESTAMP not null,
    update_time       timestamp      default CURRENT_TIMESTAMP not null,
    is_deleted        boolean        default false             not null,
    CONSTRAINT chk_ec_product_status CHECK (status IN ('ON_SALE', 'OFF_SHELF', 'OUT_OF_STOCK')),
    CONSTRAINT chk_ec_product_price CHECK (price >= 0 AND original_price >= 0),
    CONSTRAINT chk_ec_product_stock CHECK (stock >= 0)
);

COMMENT ON TABLE ec_product IS 'Simulated e-commerce SPU product table';
COMMENT ON COLUMN ec_product.uuid IS 'Public product UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN ec_product.spu_code IS 'Unique SPU business code';
COMMENT ON COLUMN ec_product.title IS 'Product display title';
COMMENT ON COLUMN ec_product.category IS 'Product category: DIGITAL, APPAREL, HOME, FRESH, BEAUTY, etc.';
COMMENT ON COLUMN ec_product.brand IS 'Brand name';
COMMENT ON COLUMN ec_product.price IS 'Current selling price (display/lowest SKU price)';
COMMENT ON COLUMN ec_product.original_price IS 'Original list price';
COMMENT ON COLUMN ec_product.stock IS 'Total available inventory across SKUs';
COMMENT ON COLUMN ec_product.specs IS 'Product specifications and attributes JSONB';
COMMENT ON COLUMN ec_product.highlights IS 'Key selling points and description';
COMMENT ON COLUMN ec_product.after_sale_policy IS 'After-sale policy JSONB: support_7day_return, warranty_months, return_condition, notes';
COMMENT ON COLUMN ec_product.image_url IS 'Main product cover image URL';
COMMENT ON COLUMN ec_product.status IS 'Listing status: ON_SALE | OFF_SHELF | OUT_OF_STOCK';

CREATE UNIQUE INDEX IF NOT EXISTS uk_ec_product_uuid ON ec_product (uuid);
CREATE UNIQUE INDEX IF NOT EXISTS uk_ec_product_spu_code ON ec_product (spu_code);
CREATE INDEX IF NOT EXISTS idx_ec_product_category_status ON ec_product (category, status);

DROP TRIGGER IF EXISTS trigger_ec_product_update_time ON ec_product;
CREATE TRIGGER trigger_ec_product_update_time
    BEFORE UPDATE
    ON ec_product
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();


-- 2. ec_product_sku: simulated e-commerce SKU table
CREATE TABLE IF NOT EXISTS ec_product_sku
(
    id             bigserial primary key,
    uuid           varchar(32)    default ''                not null,
    product_id     bigint         default 0                 not null,
    product_uuid   varchar(32)    default ''                not null,
    sku_code       varchar(64)    default ''                not null,
    sku_name       varchar(255)   default ''                not null,
    spec_values    jsonb          default '{}'              not null,
    price          numeric(12, 2) default 0.00              not null,
    original_price numeric(12, 2) default 0.00              not null,
    stock          int            default 0                 not null,
    image_url      varchar(512)   default ''                not null,
    status         varchar(32)    default 'ON_SALE'         not null,
    create_time    timestamp      default CURRENT_TIMESTAMP not null,
    update_time    timestamp      default CURRENT_TIMESTAMP not null,
    is_deleted     boolean        default false             not null,
    CONSTRAINT chk_ec_product_sku_status CHECK (status IN ('ON_SALE', 'OFF_SHELF', 'OUT_OF_STOCK')),
    CONSTRAINT chk_ec_product_sku_price CHECK (price >= 0 AND original_price >= 0),
    CONSTRAINT chk_ec_product_sku_stock CHECK (stock >= 0)
);

COMMENT ON TABLE ec_product_sku IS 'Simulated e-commerce product SKU table';
COMMENT ON COLUMN ec_product_sku.uuid IS 'Public SKU UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN ec_product_sku.product_id IS 'Owning product internal id (ec_product.id)';
COMMENT ON COLUMN ec_product_sku.product_uuid IS 'Owning product UUID (ec_product.uuid)';
COMMENT ON COLUMN ec_product_sku.sku_code IS 'Unique SKU business code';
COMMENT ON COLUMN ec_product_sku.sku_name IS 'SKU variant display name';
COMMENT ON COLUMN ec_product_sku.spec_values IS 'SKU concrete spec key-value map JSONB';
COMMENT ON COLUMN ec_product_sku.price IS 'SKU current selling price';
COMMENT ON COLUMN ec_product_sku.original_price IS 'SKU original list price';
COMMENT ON COLUMN ec_product_sku.stock IS 'SKU available stock';
COMMENT ON COLUMN ec_product_sku.status IS 'SKU status: ON_SALE | OFF_SHELF | OUT_OF_STOCK';

CREATE UNIQUE INDEX IF NOT EXISTS uk_ec_product_sku_uuid ON ec_product_sku (uuid);
CREATE UNIQUE INDEX IF NOT EXISTS uk_ec_product_sku_code ON ec_product_sku (sku_code);
CREATE INDEX IF NOT EXISTS idx_ec_product_sku_product ON ec_product_sku (product_id);
CREATE INDEX IF NOT EXISTS idx_ec_product_sku_product_uuid ON ec_product_sku (product_uuid);

DROP TRIGGER IF EXISTS trigger_ec_product_sku_update_time ON ec_product_sku;
CREATE TRIGGER trigger_ec_product_sku_update_time
    BEFORE UPDATE
    ON ec_product_sku
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();


-- 3. ec_order: simulated e-commerce order header
CREATE TABLE IF NOT EXISTS ec_order
(
    id               bigserial primary key,
    uuid             varchar(32)    default ''                not null,
    order_no         varchar(64)    default ''                not null,
    buyer_id         varchar(64)    default ''                not null,
    status           varchar(32)    default 'PENDING_PAY'     not null,
    total_amount     numeric(12, 2) default 0.00              not null,
    pay_amount       numeric(12, 2) default 0.00              not null,
    receiver_name    varchar(64)    default ''                not null,
    receiver_phone   varchar(32)    default ''                not null,
    shipping_address varchar(512)   default ''                not null,
    buyer_remark     varchar(500)   default ''                not null,
    cancel_reason    varchar(255)   default ''                not null,
    paid_at          timestamp,
    shipped_at       timestamp,
    delivered_at     timestamp,
    completed_at     timestamp,
    cancelled_at     timestamp,
    create_time      timestamp      default CURRENT_TIMESTAMP not null,
    update_time      timestamp      default CURRENT_TIMESTAMP not null,
    is_deleted       boolean        default false             not null,
    CONSTRAINT chk_ec_order_status CHECK (status IN (
        'PENDING_PAY', 'PAID_UNSHIPPED', 'SHIPPED', 'DELIVERED', 'AFTER_SALE', 'COMPLETED', 'CANCELLED'
    )),
    CONSTRAINT chk_ec_order_amount CHECK (total_amount >= 0 AND pay_amount >= 0)
);

COMMENT ON TABLE ec_order IS 'Simulated e-commerce order table';
COMMENT ON COLUMN ec_order.uuid IS 'Public order UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN ec_order.order_no IS 'Unique order business number';
COMMENT ON COLUMN ec_order.buyer_id IS 'External buyer identifier (matches cs_customer.external_buyer_id)';
COMMENT ON COLUMN ec_order.status IS 'Order status: PENDING_PAY | PAID_UNSHIPPED | SHIPPED | DELIVERED | AFTER_SALE | COMPLETED | CANCELLED';
COMMENT ON COLUMN ec_order.total_amount IS 'Total order amount before discount';
COMMENT ON COLUMN ec_order.pay_amount IS 'Actual paid amount';
COMMENT ON COLUMN ec_order.receiver_name IS 'Consignee name';
COMMENT ON COLUMN ec_order.receiver_phone IS 'Consignee phone number';
COMMENT ON COLUMN ec_order.shipping_address IS 'Full shipping address';

CREATE UNIQUE INDEX IF NOT EXISTS uk_ec_order_uuid ON ec_order (uuid);
CREATE UNIQUE INDEX IF NOT EXISTS uk_ec_order_no ON ec_order (order_no);
CREATE INDEX IF NOT EXISTS idx_ec_order_buyer_status ON ec_order (buyer_id, status);
CREATE INDEX IF NOT EXISTS idx_ec_order_create_time ON ec_order (create_time DESC);

DROP TRIGGER IF EXISTS trigger_ec_order_update_time ON ec_order;
CREATE TRIGGER trigger_ec_order_update_time
    BEFORE UPDATE
    ON ec_order
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();


-- 4. ec_order_item: simulated e-commerce order line items
CREATE TABLE IF NOT EXISTS ec_order_item
(
    id                  bigserial primary key,
    uuid                varchar(32)    default ''                not null,
    order_id            bigint         default 0                 not null,
    order_uuid          varchar(32)    default ''                not null,
    order_no            varchar(64)    default ''                not null,
    product_id          bigint         default 0                 not null,
    product_uuid        varchar(32)    default ''                not null,
    sku_id              bigint         default 0                 not null,
    sku_uuid            varchar(32)    default ''                not null,
    product_title       varchar(255)   default ''                not null,
    sku_name            varchar(255)   default ''                not null,
    sku_specs           jsonb          default '{}'              not null,
    image_url           varchar(512)   default ''                not null,
    unit_price          numeric(12, 2) default 0.00              not null,
    quantity            int            default 1                 not null,
    subtotal_amount     numeric(12, 2) default 0.00              not null,
    support_7day_return boolean        default true              not null,
    create_time         timestamp      default CURRENT_TIMESTAMP not null,
    update_time         timestamp      default CURRENT_TIMESTAMP not null,
    is_deleted          boolean        default false             not null,
    CONSTRAINT chk_ec_order_item_qty CHECK (quantity >= 1),
    CONSTRAINT chk_ec_order_item_price CHECK (unit_price >= 0 AND subtotal_amount >= 0)
);

COMMENT ON TABLE ec_order_item IS 'Simulated e-commerce order line items';
COMMENT ON COLUMN ec_order_item.uuid IS 'Public order item UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN ec_order_item.order_id IS 'Owning order internal id (ec_order.id)';
COMMENT ON COLUMN ec_order_item.order_uuid IS 'Owning order UUID (ec_order.uuid)';
COMMENT ON COLUMN ec_order_item.order_no IS 'Owning order number (ec_order.order_no)';
COMMENT ON COLUMN ec_order_item.support_7day_return IS 'Snapshot of whether this item supports 7-day no-reason return at purchase time';

CREATE UNIQUE INDEX IF NOT EXISTS uk_ec_order_item_uuid ON ec_order_item (uuid);
CREATE INDEX IF NOT EXISTS idx_ec_order_item_order ON ec_order_item (order_id);
CREATE INDEX IF NOT EXISTS idx_ec_order_item_order_no ON ec_order_item (order_no);

DROP TRIGGER IF EXISTS trigger_ec_order_item_update_time ON ec_order_item;
CREATE TRIGGER trigger_ec_order_item_update_time
    BEFORE UPDATE
    ON ec_order_item
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();


-- 5. ec_logistics: simulated logistics & tracking trajectory
CREATE TABLE IF NOT EXISTS ec_logistics
(
    id                 bigserial primary key,
    uuid               varchar(32)  default ''                not null,
    order_id           bigint       default 0                 not null,
    order_uuid         varchar(32)  default ''                not null,
    order_no           varchar(64)  default ''                not null,
    carrier_code       varchar(32)  default ''                not null,
    carrier_name       varchar(64)  default ''                not null,
    tracking_no        varchar(64)  default ''                not null,
    status             varchar(32)  default 'IN_TRANSIT'      not null,
    tracks             jsonb        default '[]'              not null,
    estimated_delivery timestamp,
    exception_reason   varchar(255) default ''                not null,
    create_time        timestamp    default CURRENT_TIMESTAMP not null,
    update_time        timestamp    default CURRENT_TIMESTAMP not null,
    is_deleted         boolean      default false             not null,
    CONSTRAINT chk_ec_logistics_status CHECK (status IN (
        'IN_TRANSIT', 'OUT_FOR_DELIVERY', 'DELIVERED', 'EXCEPTION'
    ))
);

COMMENT ON TABLE ec_logistics IS 'Simulated e-commerce logistics & tracking events';
COMMENT ON COLUMN ec_logistics.uuid IS 'Public logistics UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN ec_logistics.order_id IS 'Owning order internal id (ec_order.id)';
COMMENT ON COLUMN ec_logistics.order_uuid IS 'Owning order UUID (ec_order.uuid)';
COMMENT ON COLUMN ec_logistics.order_no IS 'Owning order number (ec_order.order_no)';
COMMENT ON COLUMN ec_logistics.status IS 'Logistics status: IN_TRANSIT | OUT_FOR_DELIVERY | DELIVERED | EXCEPTION';
COMMENT ON COLUMN ec_logistics.tracks IS 'Tracking timeline JSONB array: [{time, location, status, description}]';
COMMENT ON COLUMN ec_logistics.exception_reason IS 'Exception explanation when status is EXCEPTION';

CREATE UNIQUE INDEX IF NOT EXISTS uk_ec_logistics_uuid ON ec_logistics (uuid);
CREATE UNIQUE INDEX IF NOT EXISTS uk_ec_logistics_order_no ON ec_logistics (order_no);
CREATE INDEX IF NOT EXISTS idx_ec_logistics_tracking_no ON ec_logistics (tracking_no);

DROP TRIGGER IF EXISTS trigger_ec_logistics_update_time ON ec_logistics;
CREATE TRIGGER trigger_ec_logistics_update_time
    BEFORE UPDATE
    ON ec_logistics
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();


-- 6. ec_after_sale: simulated after-sale / refund / exchange records
CREATE TABLE IF NOT EXISTS ec_after_sale
(
    id                 bigserial primary key,
    uuid               varchar(32)    default ''                not null,
    after_sale_no      varchar(64)    default ''                not null,
    order_id           bigint         default 0                 not null,
    order_uuid         varchar(32)    default ''                not null,
    order_no           varchar(64)    default ''                not null,
    buyer_id           varchar(64)    default ''                not null,
    type               varchar(32)    default 'RETURN_REFUND'   not null,
    reason             varchar(500)   default ''                not null,
    refund_amount      numeric(12, 2) default 0.00              not null,
    evidence_images    jsonb          default '[]'              not null,
    status             varchar(32)    default 'PENDING_REVIEW'  not null,
    return_tracking_no varchar(64)    default ''                not null,
    audit_remark       varchar(500)   default ''                not null,
    audited_by         varchar(64)    default ''                not null,
    audited_at         timestamp,
    create_time        timestamp      default CURRENT_TIMESTAMP not null,
    update_time        timestamp      default CURRENT_TIMESTAMP not null,
    is_deleted         boolean        default false             not null,
    CONSTRAINT chk_ec_after_sale_type CHECK (type IN ('REFUND_ONLY', 'RETURN_REFUND', 'EXCHANGE')),
    CONSTRAINT chk_ec_after_sale_status CHECK (status IN (
        'PENDING_REVIEW', 'APPROVED', 'RETURNING', 'REFUNDED', 'REJECTED'
    )),
    CONSTRAINT chk_ec_after_sale_refund CHECK (refund_amount >= 0)
);

COMMENT ON TABLE ec_after_sale IS 'Simulated e-commerce after-sale applications';
COMMENT ON COLUMN ec_after_sale.uuid IS 'Public after-sale UUID (UUIDv7, 32 chars without dashes)';
COMMENT ON COLUMN ec_after_sale.after_sale_no IS 'Unique after-sale business number';
COMMENT ON COLUMN ec_after_sale.order_id IS 'Related order internal id (ec_order.id)';
COMMENT ON COLUMN ec_after_sale.order_uuid IS 'Related order UUID (ec_order.uuid)';
COMMENT ON COLUMN ec_after_sale.order_no IS 'Related order number (ec_order.order_no)';
COMMENT ON COLUMN ec_after_sale.buyer_id IS 'External buyer id (matches cs_customer.external_buyer_id)';
COMMENT ON COLUMN ec_after_sale.type IS 'After-sale type: REFUND_ONLY | RETURN_REFUND | EXCHANGE';
COMMENT ON COLUMN ec_after_sale.status IS 'After-sale status: PENDING_REVIEW | APPROVED | RETURNING | REFUNDED | REJECTED';
COMMENT ON COLUMN ec_after_sale.evidence_images IS 'Evidence image URLs/UUIDs JSONB array';

CREATE UNIQUE INDEX IF NOT EXISTS uk_ec_after_sale_uuid ON ec_after_sale (uuid);
CREATE UNIQUE INDEX IF NOT EXISTS uk_ec_after_sale_no ON ec_after_sale (after_sale_no);
CREATE INDEX IF NOT EXISTS idx_ec_after_sale_order_no ON ec_after_sale (order_no);
CREATE INDEX IF NOT EXISTS idx_ec_after_sale_buyer_status ON ec_after_sale (buyer_id, status);

DROP TRIGGER IF EXISTS trigger_ec_after_sale_update_time ON ec_after_sale;
CREATE TRIGGER trigger_ec_after_sale_update_time
    BEFORE UPDATE
    ON ec_after_sale
    FOR EACH ROW
EXECUTE PROCEDURE update_modified_column();
