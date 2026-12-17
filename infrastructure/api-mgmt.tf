locals {
  apim_suffix = var.apim_suffix == "" ? var.env : var.apim_suffix
  apim_name   = "cft-api-mgmt-${local.apim_suffix}"
  apim_rg     = "cft-${var.env}-network-rg"
  apim_policy = templatefile("${path.module}/api-mgmt-policy.xml", {
    tenant_id = data.azurerm_client_config.current.tenant_id
    audience  = data.azurerm_key_vault_secret.api_app_registration_id.value
  })
}

data "azurerm_client_config" "current" {}

data "azurerm_key_vault_secret" "api_app_registration_id" {
  name         = "api-app-reg-id"
  key_vault_id = data.azurerm_key_vault.fact_kv.id
}

data "http" "openapi" {
  url = "https://raw.githubusercontent.com/hmcts/cnp-api-docs/refs/heads/master/docs/specs/fact-data-api-apim.json"

  request_headers = {
    Accept = "application/json"
  }

  retry {
    attempts = 4
  }

  lifecycle {
    postcondition {
      condition     = self.status_code == 200
      error_message = "The published FACT APIM OpenAPI specification could not be downloaded."
    }

    postcondition {
      condition     = can(jsondecode(self.response_body))
      error_message = "The published FACT APIM OpenAPI specification is not valid JSON."
    }
  }
}

module "api_mgmt_product" {
  source = "git@github.com:hmcts/cnp-module-api-mgmt-product?ref=master"

  api_mgmt_name                 = local.apim_name
  api_mgmt_rg                   = local.apim_rg
  name                          = "fact-data-api"
  product_access_control_groups = ["developers"]
  approval_required             = false
  subscription_required         = false

  providers = {
    azurerm = azurerm.aks-cftapps
  }
}

data "azurerm_api_management" "shared" {
  provider = azurerm.aks-cftapps

  name                = local.apim_name
  resource_group_name = local.apim_rg
}

resource "azapi_resource" "api_mgmt" {
  provider = azapi.aks-cftapps

  type      = "Microsoft.ApiManagement/service/apis@2022-08-01"
  name      = "fact-data-api;rev=1"
  parent_id = data.azurerm_api_management.shared.id

  update_headers = {
    "If-Match" = "*"
  }

  # Send protocols with the import to avoid AzureRM's spec-only update regression.
  body = {
    properties = {
      displayName          = "FACT Data API"
      apiRevision          = "1"
      path                 = "fact"
      protocols            = ["https", "http"]
      subscriptionRequired = false
      format               = "openapi+json"
      value                = data.http.openapi.response_body

      serviceUrl = var.env == "prod" ? (
        "https://${var.product}-${var.component}.platform.hmcts.net"
        ) : (
        "https://${var.product}-${var.component}.${var.env}.platform.hmcts.net"
      )
    }
  }
}

resource "azurerm_api_management_product_api" "api_mgmt" {
  provider = azurerm.aks-cftapps

  api_name            = "fact-data-api"
  api_management_name = local.apim_name
  resource_group_name = local.apim_rg
  product_id          = module.api_mgmt_product.product_id

  depends_on = [azapi_resource.api_mgmt]
}

module "api_mgmt_policy" {
  source = "git@github.com:hmcts/cnp-module-api-mgmt-api-policy?ref=master"

  api_mgmt_name          = local.apim_name
  api_mgmt_rg            = local.apim_rg
  api_name               = "fact-data-api"
  api_policy_xml_content = local.apim_policy

  providers = {
    azurerm = azurerm.aks-cftapps
  }

  depends_on = [
    azapi_resource.api_mgmt
  ]
}

removed {
  from = module.api_mgmt.azurerm_api_management_api.api

  lifecycle {
    destroy = false
  }
}

import {
  to = azapi_resource.api_mgmt
  id = "${data.azurerm_api_management.shared.id}/apis/fact-data-api;rev=1"
}

moved {
  from = module.api_mgmt.azurerm_api_management_product_api.link_to_product[0]
  to   = azurerm_api_management_product_api.api_mgmt
}
