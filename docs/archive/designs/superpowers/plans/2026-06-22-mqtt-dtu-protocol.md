# MQTT DTU Protocol Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the current DTU HTTP/mock interaction path with an MQTT-based NMS-DTU protocol layer that follows `docs/线架系统功能需求与MQTT协议设计.md`.

**Architecture:** Keep REST APIs for the web management console. Add a backend MQTT protocol layer that subscribes to DTU uplink topics, stores idempotent message records, updates DTU/panel/port/alarm/command state, and publishes downlink control commands to DTU control topics.

**Tech Stack:** Spring Boot 3, Java 17, Eclipse Paho MQTT client, PostgreSQL/Flyway, Mosquitto in Docker Compose.

---

### Task 1: Protocol Model and Topic Parser

**Files:**
- Create: `backend/src/main/java/com/smartpatch/panel/mqtt/MqttEnvelope.java`
- Create: `backend/src/main/java/com/smartpatch/panel/mqtt/MqttTopic.java`
- Create: `backend/src/main/java/com/smartpatch/panel/mqtt/MqttTopicRouter.java`
- Test: `backend/src/test/java/com/smartpatch/panel/mqtt/MqttTopicRouterTest.java`

- [ ] Write failing tests for customer-scoped DTU, patch panel, jumper, env, and broadcast topics.
- [ ] Implement immutable topic parsing with explicit message kinds.
- [ ] Run `mvn -q -Dtest=MqttTopicRouterTest test`.

### Task 2: Inbound MQTT Message Processing

**Files:**
- Create: `backend/src/main/java/com/smartpatch/panel/mqtt/MqttMessageProcessor.java`
- Create: `backend/src/main/java/com/smartpatch/panel/mqtt/MqttProtocolException.java`
- Test: `backend/src/test/java/com/smartpatch/panel/mqtt/MqttMessageProcessorTest.java`
- Modify: `backend/src/main/resources/db/migration/V12__mqtt_dtu_protocol.sql`

- [ ] Write failing tests for register, status, event, alarm, response, and duplicate `msg_id` behavior.
- [ ] Insert every accepted MQTT message into `mqtt_messages`.
- [ ] Upsert DTU registration/status into `dtu_controllers`.
- [ ] Upsert panel and port snapshots into `dtu_panels` and `dtu_port_states`.
- [ ] Convert DTU alarms into existing `alerts`.
- [ ] Match DTU responses back to `commands.mqtt_msg_id`.

### Task 3: MQTT Client and Command Publishing

**Files:**
- Create: `backend/src/main/java/com/smartpatch/panel/config/MqttProperties.java`
- Create: `backend/src/main/java/com/smartpatch/panel/mqtt/MqttGateway.java`
- Create: `backend/src/main/java/com/smartpatch/panel/mqtt/PahoMqttGateway.java`
- Create: `backend/src/main/java/com/smartpatch/panel/mqtt/CommandMqttService.java`
- Modify: `backend/src/main/java/com/smartpatch/panel/controller/CommandActionController.java`
- Test: `backend/src/test/java/com/smartpatch/panel/mqtt/CommandMqttServiceTest.java`

- [ ] Write failing tests proving command execution publishes a `CONTROL` envelope to `线架系统/{customer_id}/dtu/{dtu_id}/control`.
- [ ] Add MQTT application properties and register them with Spring.
- [ ] Implement disabled-by-default-safe startup when MQTT is unavailable only if `app.mqtt.enabled=false`; otherwise fail visibly.
- [ ] Replace mock command success with publish-and-running state.

### Task 4: Deployment and Documentation

**Files:**
- Modify: `backend/pom.xml`
- Modify: `backend/src/main/resources/application.yml`
- Modify: `docker-compose.yml`
- Create: `mosquitto/mosquitto.conf`
- Modify: `.env.example`
- Modify: `README.md`

- [ ] Add Eclipse Paho dependency.
- [ ] Add Mosquitto service and expose 1883.
- [ ] Add MQTT env vars: broker URI, client ID, username/password, root topic, customer ID.
- [ ] Document MQTT topics, test workflow, and command execution behavior.
- [ ] Run `mvn -q test`.
