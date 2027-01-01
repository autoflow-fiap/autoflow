"""Black-box, distributed test for the first Fase 4 vertical slice (local Compose only)."""

from __future__ import annotations

import datetime as dt
import hashlib
import hmac
import json
import random
import subprocess
import time
import xml.etree.ElementTree as ET
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
COMPOSE = ["docker", "compose", "--env-file", str(ROOT / "local" / ".env"),
           "-f", str(ROOT / "local" / "compose.yml")]
ATTENDANCE = "http://localhost:8082"
EXECUTION = "http://localhost:8084"
EXTENDDB = "http://localhost:8000/"
BRANCH_ID = str(uuid.uuid4())
ASYNC_REDELIVERY_TIMEOUT = 45  # one SQS visibility timeout plus processing/ack slack
# Public AWS documentation sample values used only to sign requests to the local ExtendDB emulator.
DYNAMODB_ACCESS_KEY = "AKIAIOSFODNN7EXAMPLE"
DYNAMODB_SECRET_KEY = "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY"


def call(method: str, url: str, body: dict | None = None, headers: dict | None = None) -> dict:
    request_headers = {"Accept": "application/json", **(headers or {})}
    data = None
    if body is not None:
        request_headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode()
    request = urllib.request.Request(url, data=data, headers=request_headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=8) as response:
            payload = response.read()
            return json.loads(payload) if payload else {}
    except urllib.error.HTTPError as error:
        raise AssertionError(f"{method} {url} returned {error.code}: {error.read().decode()}") from error


def eventually(description: str, check, timeout: float = 90, interval: float = 0.5):
    deadline = time.monotonic() + timeout
    last_error = None
    while time.monotonic() < deadline:
        try:
            result = check()
            if result:
                return result
        except Exception as error:  # service startup or queue delivery is asynchronous
            last_error = error
        time.sleep(interval)
    raise AssertionError(f"Timeout waiting for {description}; last error: {last_error}")


def psql(service: str, database: str, sql: str) -> str:
    user = "autoflow_atendimento" if service == "atendimento-postgres" else "autoflow_billing"
    result = subprocess.run(COMPOSE + ["exec", "-T", service, "psql", "-U", user, "-d", database,
                                       "-At", "-c", sql], check=False, capture_output=True, text=True,
                           encoding="utf-8", timeout=15)
    if result.returncode != 0:
        raise AssertionError(f"psql failed ({result.returncode}): {result.stderr.strip()}")
    return result.stdout.strip()


def get_item(pk: str, sk: str) -> dict | None:
    payload = {"TableName": "autoflow-execucao", "Key": {"pk": {"S": pk}, "sk": {"S": sk}}}
    response = dynamodb_request("DynamoDB_20120810.GetItem", payload)
    return response.get("Item") or None


def dynamodb_request(target: str, payload: dict) -> dict:
    body = json.dumps(payload, separators=(",", ":")).encode()
    now = dt.datetime.now(dt.timezone.utc)
    amz_date = now.strftime("%Y%m%dT%H%M%SZ")
    date = now.strftime("%Y%m%d")
    payload_hash = hashlib.sha256(body).hexdigest()
    headers = {
        "content-type": "application/x-amz-json-1.0",
        "host": "localhost:8000",
        "x-amz-date": amz_date,
        "x-amz-target": target,
        "x-amz-content-sha256": payload_hash,
    }
    signed_headers = ";".join(sorted(headers))
    canonical_headers = "".join(f"{key}:{headers[key].strip()}\n" for key in sorted(headers))
    canonical_request = "\n".join(("POST", "/", "", canonical_headers, signed_headers, payload_hash))
    scope = f"{date}/us-east-1/dynamodb/aws4_request"
    string_to_sign = "\n".join(("AWS4-HMAC-SHA256", amz_date, scope,
                                 hashlib.sha256(canonical_request.encode()).hexdigest()))
    def sign(key: bytes, value: str) -> bytes:
        return hmac.new(key, value.encode(), hashlib.sha256).digest()
    date_key = sign(b"AWS4" + DYNAMODB_SECRET_KEY.encode(), date)
    region_key = sign(date_key, "us-east-1")
    service_key = sign(region_key, "dynamodb")
    signing_key = sign(service_key, "aws4_request")
    signature = hmac.new(signing_key, string_to_sign.encode(), hashlib.sha256).hexdigest()
    headers["Authorization"] = (f"AWS4-HMAC-SHA256 Credential={DYNAMODB_ACCESS_KEY}/{scope}, "
                                f"SignedHeaders={signed_headers}, Signature={signature}")
    request = urllib.request.Request(EXTENDDB, data=body, method="POST", headers=headers)
    try:
        with urllib.request.urlopen(request, timeout=5) as response:
            return json.loads(response.read())
    except urllib.error.HTTPError as error:
        raise AssertionError(f"DynamoDB request failed: {error.code}: {error.read().decode()}") from error


def dynamo_json(pk: str, sk: str) -> dict:
    item = eventually(f"ExtendDB item {pk}/{sk}", lambda: get_item(pk, sk))
    return json.loads(item["json"]["S"])


def named_uuid(name: str) -> str:
    return str(uuid.UUID(bytes=hashlib.md5(name.encode()).digest(), version=3))


def send_sqs(queue: str, body: dict | str) -> None:
    message_body = body if isinstance(body, str) else json.dumps(body, separators=(",", ":"), ensure_ascii=False)
    form = urllib.parse.urlencode({"Action": "SendMessage", "Version": "2012-11-05",
                                   "MessageBody": message_body}).encode()
    request = urllib.request.Request(f"http://localhost:9324/000000000000/{queue}", data=form,
                                     headers={"Content-Type": "application/x-www-form-urlencoded"})
    with urllib.request.urlopen(request, timeout=5) as response:
        if response.status != 200:
            raise AssertionError(f"ElasticMQ returned {response.status} for {queue}")


def queue_message_counts(queue: str) -> tuple[int, int]:
    form = urllib.parse.urlencode({"Action": "GetQueueAttributes", "Version": "2012-11-05",
                                   "AttributeName.1": "ApproximateNumberOfMessages",
                                   "AttributeName.2": "ApproximateNumberOfMessagesNotVisible"}).encode()
    request = urllib.request.Request(f"http://localhost:9324/000000000000/{queue}", data=form,
                                     headers={"Content-Type": "application/x-www-form-urlencoded"})
    with urllib.request.urlopen(request, timeout=5) as response:
        root = ET.fromstring(response.read())
    attributes = {}
    for item in root.iter():
        if item.tag.endswith("Attribute"):
            name = next((child.text for child in item if child.tag.endswith("Name")), None)
            value = next((child.text for child in item if child.tag.endswith("Value")), None)
            if name and value is not None:
                attributes[name] = int(value)
    return (attributes["ApproximateNumberOfMessages"],
            attributes["ApproximateNumberOfMessagesNotVisible"])


def queue_drain_observed(queue: str, consecutive_observations: int = 3):
    empty_observations = 0

    def check() -> bool:
        nonlocal empty_observations
        if queue_message_counts(queue) != (0, 0):
            empty_observations = 0
            return False
        empty_observations += 1
        return empty_observations >= consecutive_observations

    return check


def main() -> None:
    health_urls = [f"{ATTENDANCE}/actuator/health/readiness",
                   "http://localhost:8083/actuator/health/readiness",
                   f"{EXECUTION}/actuator/health/readiness"]
    for url in health_urls:
        eventually(f"healthy service {url}", lambda url=url: call("GET", url).get("status") == "UP")

    login = call("POST", f"{ATTENDANCE}/auth/login", {"cpfCnpj": "52998224725", "senha": "Senha@1234"})
    token = login["token"]
    auth = {"Authorization": f"Bearer {token}"}
    service_id = int(psql("atendimento-postgres", "autoflow_atendimento",
                          "SELECT id FROM servicos ORDER BY id LIMIT 1"))
    idempotency_key = f"f4-02-first-flow-{uuid.uuid4()}"
    plate = f"TST{random.randint(0, 9)}{chr(random.randint(65, 90))}{random.randint(10, 99)}"
    order_request = {"cpfCnpj": "11144477735", "veiculo": {"placa": plate, "marca": "Toyota",
                     "modelo": "Etios", "ano": 2018}, "servicosSolicitados": [{"servicoId": service_id}]}
    headers = {**auth, "Idempotency-Key": idempotency_key, "X-Branch-Id": BRANCH_ID}
    opened = call("POST", f"{ATTENDANCE}/ordens-servico", order_request, headers)
    repeated = call("POST", f"{ATTENDANCE}/ordens-servico", order_request, headers)
    order_id = int(opened["id"])
    assert int(repeated["id"]) == order_id, "Idempotency-Key opened a second OS"
    conflicting_request = {**order_request, "veiculo": {**order_request["veiculo"], "modelo": "Etios alterado"}}
    try:
        call("POST", f"{ATTENDANCE}/ordens-servico", conflicting_request, headers)
    except AssertionError as error:
        assert "returned 409:" in str(error), f"Idempotency conflict returned an unexpected error: {error}"
    else:
        raise AssertionError("Atendimento accepted a changed body with the same Idempotency-Key")
    external, branch = psql("atendimento-postgres", "autoflow_atendimento",
                            f"SELECT os_id::text || ',' || filial_id::text FROM integration_order_identity "
                            f"WHERE ordem_servico_id = {order_id}").split(",")
    assert branch == BRANCH_ID, "Atendimento did not persist the selected branch identity"
    order_id_uuid = uuid.UUID(external)

    command_json = psql("atendimento-postgres", "autoflow_atendimento",
                        "SELECT payload_json FROM integration_outbox "
                        f"WHERE tipo_mensagem='execution.diagnosis.start.v1' "
                        f"AND payload_json::jsonb ->> 'ordemServicoId' = '{external}' ORDER BY id LIMIT 1")
    command = json.loads(command_json)
    assert command["naturezaMensagem"] == "command" and "dados" in command
    assert command["filialId"] == branch and command["dados"].keys() == {"diagnosticoId"}
    diagnosis_id = command["dados"]["diagnosticoId"]
    saga_id = command["idSaga"]
    correlation_id = command["correlationId"]
    local_identity = eventually("Execution's independent OS mapping", lambda: get_item("INTEGRATION_ORDER", external))
    execution_local_id = json.loads(local_identity["json"]["S"])["localOsId"]
    assert execution_local_id > 0
    execution_order = dynamo_json(f"OS#{execution_local_id}", "ORDEM")
    assert execution_order["diagnosticoId"] == diagnosis_id
    start_event_id = named_uuid(f"diagnosis-started:{diagnosis_id}")
    start_outbox = dynamo_json("OUTBOX", start_event_id)
    start_event = json.loads(start_outbox["corpo"])
    assert start_event["naturezaMensagem"] == "event"
    assert start_event["tipoMensagem"] == "execution.diagnosis.started.v1"
    assert dynamo_json("INBOX", command["idMensagem"])["tipo"] == "execution.diagnosis.start.v1"

    def current_status() -> str:
        return psql("atendimento-postgres", "autoflow_atendimento",
                    f"SELECT status FROM ordem_servico WHERE id = {order_id}")

    eventually("Atendimento EM_DIAGNOSTICO", lambda: current_status() == "EM_DIAGNOSTICO")
    completion = {"diagnosisId": diagnosis_id, "findings": "Falha no sistema de ignição.",
                  "proposedWork": [{"catalogItemId": str(uuid.uuid4()),
                                    "descriptionSnapshot": "Diagnóstico e reparo do sistema de ignição",
                                    "quantity": 1, "referenceUnitAmount": "428.00", "currency": "BRL"}]}
    completion_key = f"f4-02-diagnosis-completion-{uuid.uuid4()}"
    completion_headers = {**auth, "X-Branch-Id": branch, "Idempotency-Key": completion_key}
    completion_url = f"{EXECUTION}/api/v1/orders/{external}/diagnosis/completions"
    completed = call("POST", completion_url, completion, completion_headers)
    repeated_completion = call("POST", completion_url, completion, completion_headers)
    assert completed["status"] == "COMPLETED" and repeated_completion == completed
    completion_event_id = named_uuid(f"diagnosis-completed:{diagnosis_id}:1")
    completion_outbox = dynamo_json("OUTBOX", completion_event_id)
    eventually("Billing quote publication command in Atendimento Outbox", lambda: psql(
        "atendimento-postgres", "autoflow_atendimento",
        "SELECT count(*) FROM integration_outbox WHERE tipo_mensagem='billing.quote.publish.v1' "
        f"AND payload_json::jsonb ->> 'ordemServicoId' = '{external}'") == "1")
    try:
        call("POST", completion_url, {**completion, "findings": "Outro laudo"}, completion_headers)
    except AssertionError as error:
        assert "returned 409:" in str(error), f"Idempotency conflict returned an unexpected error: {error}"
    else:
        raise AssertionError("Execution accepted a changed body with the same Idempotency-Key")
    completion_event = json.loads(completion_outbox["corpo"])
    assert completion_event["dados"]["trabalhoProposto"][0]["descricaoCongelada"] == \
        "Diagnóstico e reparo do sistema de ignição"
    assert completion_event["dados"]["trabalhoProposto"][0]["valorUnitarioReferencia"] == "428.00"

    def final_status() -> bool:
        status = current_status()
        return status == "AGUARDANDO_APROVACAO"

    eventually("Atendimento AGUARDANDO_APROVACAO", final_status)
    quote_command_json = psql("atendimento-postgres", "autoflow_atendimento",
                              "SELECT payload_json FROM integration_outbox "
                              "WHERE tipo_mensagem='billing.quote.publish.v1' "
                              f"AND payload_json::jsonb ->> 'ordemServicoId' = '{external}' ORDER BY id LIMIT 1")
    quote_command = json.loads(quote_command_json)
    quote_id = quote_command["dados"]["idOrcamento"]
    assert quote_command["dados"]["referenciaOrigem"]["identificador"] == diagnosis_id
    assert quote_command["tipoAgregado"] == "quote" and quote_command["idAgregado"] == quote_id
    eventually("Billing Inbox commit", lambda: psql("billing-postgres", "autoflow_billing",
              f"SELECT count(*) FROM billing_inbox WHERE mensagem_id='{quote_command['idMensagem']}'") == "1")
    billing_rows = psql("billing-postgres", "autoflow_billing",
                        "SELECT count(*) || ',' || max(total_geral)::text FROM orcamento "
                        f"WHERE os_id='{external}' AND id_orcamento='{quote_id}'")
    assert billing_rows == "1,428.00", f"Billing did not independently persist the expected quote: {billing_rows}"
    billing_identity = psql("billing-postgres", "autoflow_billing",
                            f"SELECT id::text || ',' || filial_id::text FROM billing_order_identity WHERE os_id='{external}'")
    billing_local_id, billing_branch = billing_identity.split(",")
    assert int(billing_local_id) > 0 and billing_branch == branch
    billing_event_json = psql("billing-postgres", "autoflow_billing",
                              "SELECT payload_json FROM billing_outbox "
                              "WHERE tipo_mensagem='billing.quote.available.v1' "
                              f"AND payload_json::jsonb ->> 'ordemServicoId' = '{external}'")
    billing_event = json.loads(billing_event_json)
    assert billing_event["naturezaMensagem"] == "event" and billing_event["dados"]["idOrcamento"] == quote_id
    eventually("Atendimento Inbox commit for quote available event", lambda: psql(
        "atendimento-postgres", "autoflow_atendimento",
        f"SELECT count(*) FROM integration_inbox WHERE mensagem_id='{billing_event['idMensagem']}'") == "1")
    assert psql("billing-postgres", "autoflow_billing",
                "SELECT count(*) FROM billing_outbox WHERE tipo_mensagem='billing.quote.available.v1' "
                f"AND payload_json::jsonb ->> 'ordemServicoId' = '{external}'") == "1"
    assert psql("atendimento-postgres", "autoflow_atendimento",
                f"SELECT count(*) FROM orcamento WHERE ordem_servico_id={order_id}") == "0", \
        "Atendimento stored a Billing-owned quote"
    assert psql("atendimento-postgres", "autoflow_atendimento",
                f"SELECT count(*) FROM integration_inbox WHERE mensagem_id='{billing_event['idMensagem']}' "
                "AND tipo_mensagem='billing.quote.available.v1'") == "1"
    eventually("Atendimento quote decision checkpoint", lambda: psql(
        "atendimento-postgres", "autoflow_atendimento",
        f"SELECT count(*) FROM saga_checkpoint WHERE ordem_servico_id={order_id} "
        "AND step='AGUARDANDO_DECISAO_HUMANA'") == "1")
    history = psql("atendimento-postgres", "autoflow_atendimento",
                   "SELECT string_agg(status, '>' ORDER BY registrado_em, id) "
                   f"FROM ordem_servico_status_historico WHERE ordem_servico_id={order_id}")
    for expected in ("RECEBIDA", "EM_DIAGNOSTICO", "AGUARDANDO_ORCAMENTO", "AGUARDANDO_APROVACAO"):
        assert expected in history, f"Status history is missing {expected}: {history}"

    # Redeliver the exact start and quote commands; both Inbox records must absorb them without new effects.
    execution_commands_drained = queue_drain_observed("execution-commands")
    billing_commands_drained = queue_drain_observed("billing-commands")
    send_sqs("execution-commands", command_json)
    send_sqs("billing-commands", quote_command_json)
    eventually("duplicate start and quote commands acknowledged",
               lambda: execution_commands_drained() and billing_commands_drained(),
               timeout=ASYNC_REDELIVERY_TIMEOUT, interval=0.25)
    assert psql("atendimento-postgres", "autoflow_atendimento",
                "SELECT count(*) FROM integration_outbox WHERE tipo_mensagem='execution.diagnosis.start.v1' "
                f"AND payload_json::jsonb ->> 'ordemServicoId' = '{external}'") == "1"
    assert psql("billing-postgres", "autoflow_billing",
                f"SELECT count(*) FROM orcamento WHERE os_id='{external}' AND id_orcamento='{quote_id}'") == "1"
    assert dynamo_json("OUTBOX", start_event_id)["mensagemId"] == start_event_id

    # Redeliver the available-quote event and assert Atendimento's Inbox is idempotent too.
    attendance_events_drained = queue_drain_observed("atendimento-events")
    send_sqs("atendimento-events", billing_event_json)
    send_sqs("atendimento-events", billing_event_json)
    eventually("duplicate quote events acknowledged", attendance_events_drained,
               timeout=ASYNC_REDELIVERY_TIMEOUT, interval=0.25)
    assert psql("atendimento-postgres", "autoflow_atendimento",
                f"SELECT count(*) FROM integration_inbox WHERE mensagem_id='{billing_event['idMensagem']}'") == "1"
    assert current_status() == "AGUARDANDO_APROVACAO"
    assert psql("atendimento-postgres", "autoflow_atendimento",
                f"SELECT count(*) FROM ordem_servico_status_historico WHERE ordem_servico_id={order_id} "
                "AND status='AGUARDANDO_APROVACAO'") == "1"

    # A late, distinct diagnosis.started fact exercises out-of-order handling after the quote is available.
    late_id = str(uuid.uuid4())
    late_event = {"naturezaMensagem": "event", "tipoMensagem": "execution.diagnosis.started.v1",
                  "versaoEsquema": 1, "idMensagem": late_id, "servicoOrigem": "execution",
                  "ordemServicoId": external, "filialId": branch, "correlationId": correlation_id,
                  "idCausadora": command["idMensagem"], "idSaga": saga_id, "chaveIdempotencia": f"late-start-{late_id}",
                  "tipoAgregado": "diagnosis", "idAgregado": diagnosis_id, "versaoAgregado": 1,
                  "sequenciaPublicacao": 1, "ocorridoEm": dt.datetime.now(dt.timezone.utc).isoformat(),
                  "dados": {"diagnosticoId": diagnosis_id, "revisaoDiagnostico": 1,
                            "iniciadoEm": start_event["dados"]["iniciadoEm"]}}
    send_sqs("atendimento-events", late_event)
    eventually("late start fact Inbox record", lambda: psql("atendimento-postgres", "autoflow_atendimento",
              f"SELECT count(*) FROM integration_inbox WHERE mensagem_id='{late_id}'") == "1")
    late_event_drained = queue_drain_observed("atendimento-events")
    send_sqs("atendimento-events", late_event)
    eventually("duplicate late diagnosis event acknowledged",
               late_event_drained, timeout=ASYNC_REDELIVERY_TIMEOUT, interval=0.25)
    assert current_status() == "AGUARDANDO_APROVACAO", "Late diagnosis.started regressed the OS"
    assert psql("atendimento-postgres", "autoflow_atendimento",
                f"SELECT count(*) FROM ordem_servico_status_historico WHERE ordem_servico_id={order_id} "
                "AND status='AGUARDANDO_APROVACAO'") == "1"

    # Configure a real local stock item for the diagnosed work, then approve the Billing-owned quote.
    execution_order_view = call("GET", f"{EXECUTION}/execucao/ordens-servico/{execution_local_id}", headers=auth)
    assert len(execution_order_view["servicos"]) == 1, "Execution did not stage the diagnosed work item"
    work_service_id = execution_order_view["servicos"][0]["servicoId"]
    piece = call("POST", f"{EXECUTION}/peca-insumo",
                 {"nome": f"F4 filter {uuid.uuid4()}", "valor": 25, "quantidade": 2, "tipo": "PECA"}, auth)
    piece_id = piece["id"]
    call("PATCH", f"{EXECUTION}/execucao/ordens-servico/{execution_local_id}/servicos/"
         f"{work_service_id}/itens-necessarios", [{"pecaInsumoId": piece_id, "quantidade": 1}], auth)
    billing_quote_id = psql("billing-postgres", "autoflow_billing",
                            f"SELECT id FROM orcamento WHERE os_id='{external}' AND id_orcamento='{quote_id}'")
    assert billing_quote_id.isdigit(), "Billing quote identity was not persisted"
    call("POST", f"http://localhost:8083/orcamentos/{billing_quote_id}/aprovar", {},
         {**auth, "Idempotency-Key": f"f4-02-approve-{uuid.uuid4()}"})

    decision_event_json = psql(
        "billing-postgres", "autoflow_billing", "SELECT payload_json FROM billing_outbox "
        "WHERE tipo_mensagem='billing.quote.decision-recorded.v1' "
        f"AND payload_json::jsonb -> 'dados' ->> 'idOrcamento' = '{quote_id}' ORDER BY criado_em DESC LIMIT 1")
    assert decision_event_json, "Billing did not persist the approval decision event"
    decision_event = json.loads(decision_event_json)
    assert decision_event["naturezaMensagem"] == "event"
    assert decision_event["dados"]["decisao"] == "APPROVE"
    assert decision_event["dados"]["idOrcamento"] == quote_id
    eventually("Atendimento approval and Execution preparation command", lambda: psql(
        "atendimento-postgres", "autoflow_atendimento", "SELECT count(*) FROM integration_outbox "
        "WHERE tipo_mensagem='execution.commitment.prepare.v1' "
        f"AND payload_json::jsonb ->> 'ordemServicoId' = '{external}'") == "1")
    preparation_json = psql("atendimento-postgres", "autoflow_atendimento", "SELECT payload_json FROM integration_outbox "
                            "WHERE tipo_mensagem='execution.commitment.prepare.v1' "
                            f"AND payload_json::jsonb ->> 'ordemServicoId' = '{external}' ORDER BY id DESC LIMIT 1")
    preparation = json.loads(preparation_json)
    commitment_id = preparation["idCompromisso"]
    reservation_id = preparation["dados"]["idReserva"]
    assert preparation["dados"]["linhas"][0]["itemCatalogoId"] == completion["proposedWork"][0]["catalogItemId"]
    result_event_id = named_uuid(f"commitment-preparation-result:{reservation_id}")
    result_outbox = eventually("Execution preparation result in Outbox",
                               lambda: get_item("OUTBOX", result_event_id))
    result_event = json.loads(json.loads(result_outbox["json"]["S"])["corpo"])
    assert result_event["tipoMensagem"] == "execution.commitment.preparation-result.v1"
    assert result_event["dados"]["resultado"] == "PREPARED"
    eventually("Atendimento confirms reserved stock", lambda: psql(
        "atendimento-postgres", "autoflow_atendimento", "SELECT count(*) FROM saga_checkpoint "
        f"WHERE ordem_servico_id={order_id} AND step='PREPARADO'") == "1")
    stock_reserved = call("GET", f"{EXECUTION}/peca-insumo/{piece_id}", headers=auth)
    assert stock_reserved["reservado"] == 1 and stock_reserved["quantidade"] == 2

    call("PATCH", f"{EXECUTION}/execucao/ordens-servico/{execution_local_id}/servicos/"
         f"{work_service_id}/iniciar", {}, auth)
    eventually("Atendimento EM_EXECUCAO after physical work start", lambda: current_status() == "EM_EXECUCAO")
    stock_consumed = call("GET", f"{EXECUTION}/peca-insumo/{piece_id}", headers=auth)
    assert stock_consumed["reservado"] == 0 and stock_consumed["quantidade"] == 1
    start_id = named_uuid(f"work-started:{commitment_id}:1")
    started = eventually("Execution physical start fact in Outbox", lambda: get_item("OUTBOX", start_id))
    started_event = json.loads(json.loads(started["json"]["S"])["corpo"])
    assert started_event["tipoMensagem"] == "execution.work.started.v1"
    assert started_event["dados"]["idCompromisso"] == commitment_id

    # A separate refusal confirms the guard: reject ends the order without an Execution commitment.
    plate2 = f"TST{random.randint(0, 9)}{chr(random.randint(65, 90))}{random.randint(10, 99)}"
    order_request2 = {**order_request, "veiculo": {**order_request["veiculo"], "placa": plate2}}
    headers2 = {**auth, "Idempotency-Key": f"f4-02-reject-{uuid.uuid4()}", "X-Branch-Id": BRANCH_ID}
    opened2 = call("POST", f"{ATTENDANCE}/ordens-servico", order_request2, headers2)
    order_id2 = int(opened2["id"])
    external2, branch2 = eventually("rejected order public identity", lambda: psql(
        "atendimento-postgres", "autoflow_atendimento", "SELECT os_id::text || ',' || filial_id::text "
        f"FROM integration_order_identity WHERE ordem_servico_id={order_id2}")).split(",")
    diagnosis_command2 = json.loads(eventually("rejected order diagnosis start command", lambda: psql(
        "atendimento-postgres", "autoflow_atendimento", "SELECT payload_json FROM integration_outbox "
        "WHERE tipo_mensagem='execution.diagnosis.start.v1' "
        f"AND payload_json::jsonb ->> 'ordemServicoId' = '{external2}' ORDER BY id LIMIT 1")))
    diagnosis_id2 = diagnosis_command2["dados"]["diagnosticoId"]
    eventually("rejected order diagnosis started", lambda: psql(
        "atendimento-postgres", "autoflow_atendimento",
        f"SELECT status FROM ordem_servico WHERE id={order_id2}") == "EM_DIAGNOSTICO")
    local_identity2 = eventually("rejected order Execution mapping", lambda: get_item("INTEGRATION_ORDER", external2))
    execution_local_id2 = json.loads(local_identity2["json"]["S"])["localOsId"]
    completion2 = {**completion, "diagnosisId": diagnosis_id2,
                   "proposedWork": [{**completion["proposedWork"][0], "catalogItemId": str(uuid.uuid4())}]}
    call("POST", f"{EXECUTION}/api/v1/orders/{external2}/diagnosis/completions", completion2,
         {**auth, "X-Branch-Id": branch2, "Idempotency-Key": f"f4-02-reject-diagnosis-{uuid.uuid4()}"})
    eventually("rejected order quote available", lambda: psql(
        "atendimento-postgres", "autoflow_atendimento",
        f"SELECT status FROM ordem_servico WHERE id={order_id2}") == "AGUARDANDO_APROVACAO")
    quote_id2 = json.loads(psql("atendimento-postgres", "autoflow_atendimento", "SELECT payload_json "
                               "FROM integration_outbox WHERE tipo_mensagem='billing.quote.publish.v1' "
                               f"AND payload_json::jsonb ->> 'ordemServicoId' = '{external2}' ORDER BY id LIMIT 1"))
    quote_id2 = quote_id2["dados"]["idOrcamento"]
    billing_quote_id2 = eventually("rejected Billing quote identity", lambda: psql(
        "billing-postgres", "autoflow_billing", f"SELECT id FROM orcamento "
        f"WHERE os_id='{external2}' AND id_orcamento='{quote_id2}'"))
    call("POST", f"http://localhost:8083/orcamentos/{billing_quote_id2}/recusar",
         {"motivo": "Cliente recusou o reparo", "nome": "Cliente"},
         {**auth, "Idempotency-Key": f"f4-02-reject-quote-{uuid.uuid4()}"})
    eventually("Atendimento closes the refused order", lambda: psql(
        "atendimento-postgres", "autoflow_atendimento",
        f"SELECT status FROM ordem_servico WHERE id={order_id2}") == "ENCERRADA_SEM_REPARO")
    assert psql("atendimento-postgres", "autoflow_atendimento", "SELECT count(*) FROM integration_outbox "
                "WHERE tipo_mensagem='execution.commitment.prepare.v1' "
                f"AND payload_json::jsonb ->> 'ordemServicoId' = '{external2}'") == "0"
    assert json.loads(eventually("Billing refusal event", lambda: psql(
        "billing-postgres", "autoflow_billing", "SELECT payload_json FROM billing_outbox "
        "WHERE tipo_mensagem='billing.quote.decision-recorded.v1' "
        f"AND payload_json::jsonb -> 'dados' ->> 'idOrcamento' = '{quote_id2}' ORDER BY criado_em DESC LIMIT 1")))["dados"]["decisao"] == "REJECT"

    print("PASS: OS idempotency, independent persistence, quote approval, idempotent commitment preparation, "
          "stock reservation/consumption, physical start, refusal guard, duplicate delivery and late-event ordering")
    print(f"OS internal id={order_id}; public osId={external}; Billing local id={billing_local_id}; "
          f"Execution local id={execution_local_id}; status={current_status()}")


if __name__ == "__main__":
    main()
