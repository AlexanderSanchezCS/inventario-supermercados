# Inventario distribuido de supermercados

Proyecto integrador de Sistemas Distribuidos (UNL), implementado con Java 17,
Spring Boot, RabbitMQ, PostgreSQL, H2 y Docker Compose.

## Algoritmos seleccionados

Se implementa un algoritmo por categoría, de acuerdo con el alcance del proyecto:

| Categoría | Algoritmo elegido | Propósito |
|---|---|---|
| Sincronización de relojes | Lamport y Berkeley | Orden lógico de eventos y sincronización de relojes |
| Exclusión mutua | Servidor centralizado | Serializar operaciones sobre el mismo producto y sucursal |
| Elección de coordinador | Bully | Elegir un coordinador entre los nodos |
| Consenso bizantino | OM(1) | Acordar un ajuste tolerando hasta un nodo traidor en el modelo del ensayo |

El estado de integración puede variar mientras se fusionan las fases del equipo.
En esta rama están disponibles el reloj lógico de Lamport, la exclusión mutua
centralizada y el consenso OM(1). Berkeley y Bully siguen siendo puntos de
integración del equipo. Las variantes Ricart-Agrawala y Anillo de Token se
conservan como implementaciones de ensayo previas, pero no son los algoritmos
seleccionados para la entrega final.

## Componentes

| Carpeta | Responsabilidad |
|---|---|
| `nodo-coordinacion` | Cuatro procesos de coordinación N1–N4, puertos 8081–8084 |
| `ms-inventario` | Autoridad de escritura PostgreSQL, Outbox y endpoints de inventario, puerto 8085 |
| `api-gateway`, `ms-catalogo`, `ms-ventas`, `frontend` | Espacios reservados para fases posteriores |
| `pruebas` | Pruebas distribuidas y guion de demostración |
| `docs` | Contratos y documentos de fase |

RabbitMQ Management está disponible en `http://127.0.0.1:15672` para el entorno
local. El exchange de comunicación entre nodos es `inventario.nodos`.

## Compilar e iniciar

Ejecutar desde una terminal en la raíz del repositorio:

```bash
mvn -f nodo-coordinacion/pom.xml clean package
mvn -f ms-inventario/pom.xml clean package
docker compose up -d --build
docker compose ps
```

Los Dockerfile copian los JAR generados por Maven. No es necesario borrar
volúmenes para reconstruir. No usar `docker compose down -v`: PostgreSQL y las
réplicas locales guardan datos en volúmenes.

## Pruebas principales

Con el stack iniciado, ejecutar en una terminal desde la raíz:

```bash
python3 pruebas/probar-om1.py
python3 pruebas/probar-centralizado.py
python3 pruebas/probar-ventas.py CENTRALIZADO
python3 pruebas/probar-outbox-replicas.py
bash pruebas/probar-rabbitmq.sh
```

`pruebas/demo-final.sh` ejecuta la secuencia disponible para la exposición y
señala los pasos de Berkeley/Bully pendientes de sus respectivas integraciones.
Para detener los contenedores sin borrar datos: `docker compose down`.

## Equipo

- Alexander Sánchez
- María Chuico
- Mateo Rojas
- Cristhian Valverde
