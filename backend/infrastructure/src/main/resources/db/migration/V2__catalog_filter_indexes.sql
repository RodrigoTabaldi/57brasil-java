-- Índices de otimização para busca textual (trigram), catálogo comercial/descoberta e aplicações de veículo.
-- Compatível com rolling deploy (api-1 / api-2).

CREATE INDEX IF NOT EXISTS "IX_Products_Sku_Trgm"
    ON "Products" USING gin ("Sku" gin_trgm_ops);

CREATE INDEX IF NOT EXISTS "IX_Products_ManufacturerCode_Trgm"
    ON "Products" USING gin ("ManufacturerCode" gin_trgm_ops);

CREATE INDEX IF NOT EXISTS "IX_Products_VehicleMake_Trgm"
    ON "Products" USING gin ("VehicleMake" gin_trgm_ops);

CREATE INDEX IF NOT EXISTS "IX_Products_ShortDescription_Trgm"
    ON "Products" USING gin ("ShortDescription" gin_trgm_ops);

CREATE INDEX IF NOT EXISTS "IX_Brands_Name_Trgm"
    ON "Brands" USING gin ("Name" gin_trgm_ops);

CREATE INDEX IF NOT EXISTS "IX_Categories_Name_Trgm"
    ON "Categories" USING gin ("Name" gin_trgm_ops);

CREATE INDEX IF NOT EXISTS "IX_Products_Purchasable_Name"
    ON "Products" ("Name", "Id")
    WHERE "Published" = true AND "Inactive" = false AND "Price" > 0;

CREATE INDEX IF NOT EXISTS "IX_Products_Purchasable_Price"
    ON "Products" ("Price", "Id")
    WHERE "Published" = true AND "Inactive" = false AND "Price" > 0;

CREATE INDEX IF NOT EXISTS "IX_Products_Discovery_Visible"
    ON "Products" ("Name", "Sku")
    WHERE "CatalogVisible" = true AND "Inactive" = false;

CREATE INDEX IF NOT EXISTS "IX_ProductApplications_Product_Version_Years"
    ON "ProductApplications" ("ProductId", "VehicleVersionId", "StartYear", "EndYear");
