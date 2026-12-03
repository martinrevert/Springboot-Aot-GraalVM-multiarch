# Movie Notifier

🌐 [English](README.md) | **Español**

> **Descubrimiento automatizado de estrenos de películas, notificaciones push en tiempo real para dispositivos móviles y panel web de operaciones en vivo — compilado a código nativo para servidores edge de ultra bajo consumo.**

Movie Notifier monitorea nuevos lanzamientos de películas las 24 horas, filtra automáticamente los títulos según criterios de calidad e idioma y envía notificaciones push instantáneas a los dispositivos suscriptos a través de Firebase Cloud Messaging (FCM). Además, incluye un panel web en tiempo real para consultar el historial de películas, seguir los logs del servidor en vivo y ajustar la configuración al vuelo sin reiniciar el servicio.

---

## Qué hace la aplicación

- **Descubrimiento Inteligente de Estrenos**: Consulta periódicamente nuevos lanzamientos y notifica únicamente cuando una película supera los criterios configurados de idioma y puntaje mínimo en IMDb.
- **Notificaciones Push Instantáneas**: Envía alertas en tiempo real a dispositivos móviles mediante Firebase Cloud Messaging garantizando cero duplicados, incluso ante reinicios del servidor.
- **Gestión Autocurativa de Suscripciones**: Detecta y depura automáticamente tokens de dispositivos vencidos, desinstalados o inválidos para mantener envíos rápidos y limpios.
- **Panel Web de Operaciones en Vivo**: Interfaz web moderna que permite monitorear el estado del servicio, buscar y filtrar todo el historial de películas, ver logs del servidor en tiempo real y modificar filtros o frecuencias de consulta sin tiempo de inactividad.
- **Eficiencia para Hardware Edge**: Compilado de forma anticipada (AOT) a un binario nativo independiente, logrando arranques en menos de un segundo y un consumo mínimo de memoria RAM, ideal para hardware ARM64 de bajo consumo como una Raspberry Pi 4.

---

## Arquitectura de Alto Nivel

```mermaid
flowchart LR
    Feed[Catálogo de Estrenos] --> Backend[Motor Movie Notifier<br/>Nativo ARM64 / AMD64]
    Backend <--> DB[(MariaDB<br/>Historial y Configuración)]
    Backend --> FCM[Firebase Cloud Messaging]
    FCM --> Mobile[Dispositivos Móviles Suscriptos]
    Operator[Operador / Admin] --> Web[Panel Web en Vivo<br/>Logs y Controles en Tiempo Real]
    Web <--> Backend
```

---

## Puntos Destacados de Ingeniería

| Área | Destacado |
| :--- | :--- |
| **Rendimiento Backend** | Desarrollado con **Java 25**, **Spring Boot** y **GraalVM Native Image (AOT)** con Virtual Threads para arranque casi instantáneo y mínimo uso de memoria. |
| **Interfaz Web Full-Stack** | Dashboard web reactivo construido en **Kotlin/JS (Kobweb y Compose HTML)** detrás de un reverse proxy **Nginx** con streaming de logs en tiempo real vía Server-Sent Events (SSE). |
| **Resiliencia e Integridad** | Suscripciones idempotentes seguras ante concurrencia, deduplicación persistente, completado automático de metadatos en segundo plano y limpieza programada por retención. |
| **Configuración Dinámica en Vivo** | Los parámetros operativos (rating mínimo, intervalo de consulta, días de retención) se modifican desde la web y se aplican al instante sin redesplegar. |
| **CI/CD Multi-Arquitectura y GitOps** | Tests automatizados, compilación nativa ARM64 y publicación de contenedores en GitHub Container Registry (GHCR) con despliegue continuo GitOps vía Portainer. |

---

## Documentación

- **Documentación Técnica (Arquitectura, API, Instalación y Despliegue)**:
  - [TECHNIC.md](TECHNIC.md) (English)
  - [TECHNIC.es.md](TECHNIC.es.md) (Español)
- **Guía Operativa y Reglas para Agentes de IA**:
  - [AGENTS.md](AGENTS.md)
