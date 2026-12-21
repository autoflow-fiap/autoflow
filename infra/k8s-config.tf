locals {
  sqs_base_url = "https://sqs.${var.region_default}.amazonaws.com/${data.aws_caller_identity.current.account_id}"
  sqs_config = var.enable_sqs_messaging ? {
    SQS_PUBLISHER_ENABLED           = "true"
    SQS_CONSUMER_ENABLED            = "true"
    SQS_EXECUTION_COMMANDS_URL      = "${local.sqs_base_url}/execution-commands"
    SQS_BILLING_COMMANDS_URL        = "${local.sqs_base_url}/billing-commands"
    SQS_ATENDIMENTO_EVENTS_URL      = "${local.sqs_base_url}/atendimento-events"
    SQS_BILLING_EXECUTION_FACTS_URL = "${local.sqs_base_url}/billing-execution-facts"
    AWS_REGION                      = var.region_default
  } : {}
  base_config = yamldecode(templatefile("${path.module}/../k8s/configmap.yaml", {
    rds_address = data.terraform_remote_state.database.outputs.postgres_endpoint
  }))
  gateway_config = merge({
    CORS_ALLOWED_ORIGINS                           = join(",", sort(distinct(concat([var.gateway_public_origin], tolist(var.gateway_cors_origins)))))
    APP_PUBLIC_BASE_URL                            = "${var.gateway_public_origin}/api"
    FRONTEND_PUBLIC_BASE_URL                       = var.gateway_public_origin
    DEPLOYMENT_ENVIRONMENT                         = var.deployment_environment
    NEW_RELIC_LABELS                               = "environment:${var.deployment_environment}"
    SPRING_APPLICATION_NAME                        = "autoflow-backend"
    APP_OBSERVABILITY_HTTP_REQUEST_LOGGING_ENABLED = tostring(var.enable_http_request_logging)
  }, local.sqs_config)
}

resource "kubectl_manifest" "autoflow_config" {
  yaml_body = yamlencode(merge(local.base_config, {
    data = merge(local.base_config.data, local.gateway_config)
  }))

  depends_on = [kubectl_manifest.backend_service]
}

# O pipeline já gerencia esse Secret com scripts/apply_k8s_secret.py e valores
# protegidos. Remover apenas a gestão duplicada do state sem apagar o Secret.
removed {
  from = kubectl_manifest.autoflow_secrets

  lifecycle {
    destroy = false
  }
}
