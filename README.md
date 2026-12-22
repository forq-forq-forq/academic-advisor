# Academic Advisor

Academic planning and course recommendation web application for SDU University students. Students manage their 8-semester roadmap, validate prerequisites and credit limits, simulate GPA outcomes, export study plans to PDF, and consult an AI advisor grounded in their academic record.

## Architecture

```mermaid
flowchart LR
    U[Browser / Thymeleaf] --> SEC[Spring Security\nRBAC & CSRF]
    SEC --> WEB[Controllers & Services\n10 controllers / 16 services]
    WEB --> JPA[Spring Data JPA\n14 entities / Flyway]
    JPA --> DB[(PostgreSQL 16\nor SQLite local)]
    WEB --> PDF[Apache PDFBox\nPDF Export]
    WEB --> AI[Google Gemini API\nRestClient]
```

## Tech Stack

| Layer | Technologies |
| :--- | :--- |
| **Backend** | Java 17, Spring Boot 3.4.7, Spring MVC, Spring Data JPA, Spring Validation, Lombok |
| **Security** | Spring Security (BCrypt, RBAC for `/advisor/**`, CSRF protection, session auth, password reset tokens) |
| **Frontend** | Thymeleaf, HTML5, CSS3, local Tailwind utility layer, vanilla JS |
| **Database** | PostgreSQL 16 (Docker profile, Flyway migrations), SQLite 3.45 (local dev), H2 (test) |
| **PDF & AI** | Apache PDFBox 3.0.3, Google Gemini API (`gemini-2.5-flash-lite`) |
| **Testing** | JUnit 5, Spring Boot Test, Spring Security Test (38 test classes, 197 tests) |
| **Infrastructure** | Multi-stage Dockerfile (`temurin:17-jdk` → `17-jre-alpine`), Docker Compose, GitHub Actions CI |

## Key Features

- **Course Planner & Prerequisite Validation:** Semester cart with credit limit warnings, multi-facet catalog filtering (category, season, difficulty), and transitive prerequisite checks.
- **8-Semester Roadmap & Drafts:** Drag-and-drop multi-year roadmap, pacing strategies (`Balanced` / `Fast-track`), season-availability conflict detection, and multiple named plan drafts.
- **GPA Simulator & Academic Standing:** Credit-weighted cumulative GPA calculation, projected GPA simulation, and scholarship / academic probation risk warnings.
- **PDF Export:** Downloadable PDF generation for the semester cart and 4-year roadmap.
- **AI Advisor Copilot:** Floating chat widget backed by Google Gemini with automatic injection of the student's major, GPA, completed courses, and eligible curriculum.
- **Authentication & RBAC:** Student ID / email login, BCrypt password hashing, self-service password reset with 30-minute single-use tokens, and role guards (`STUDENT`, `ADVISOR`, `ADMIN`).

## Quick Start

### Prerequisites

- Docker and Docker Compose (recommended), or Java 17+ for local SQLite mode
- Google Gemini API key (optional; required only for AI advisor features)

### 1. Clone and configure

```bash
git clone https://github.com/forq-forq-forq/academic-advisor.git
cd academic-advisor
cp .env.example .env
```

Set `GEMINI_API_KEY` in `.env` if you want to enable the AI advisor.

### 2. Run with Docker Compose (PostgreSQL 16 + Flyway)

```bash
docker compose up --build
```

The application starts at `http://localhost:8080`.

### 3. Run locally without Docker (SQLite)

```bash
# Linux / macOS / WSL
./mvnw spring-boot:run

# Windows
mvnw.cmd spring-boot:run
```

### 4. Demo Account

| Field | Value |
| :--- | :--- |
| **Student ID** | `240103000` |
| **Email** | `240103000@sdu.edu.kz` |
| **Name** | John Doe |

## Running Tests

```bash
./mvnw clean test
```

Tests run against an in-memory H2 database in PostgreSQL compatibility mode with Flyway migrations enabled and mocked external AI calls — no Docker or API keys required.

## Project Structure

```text
academic-advisor/
├── .github/workflows/ci.yml       # Test suite (with Postgres 16) + Docker build checks
├── Dockerfile                     # Multi-stage JDK -> JRE Alpine build
├── docker-compose.yml             # App + PostgreSQL 16 with healthcheck
├── docs/
│   ├── architecture/              # Baseline architecture & system overview
│   ├── db/schema.md               # Database schema and ER diagram
│   └── adr/                       # Architecture Decision Records
├── src/main/java/kz/edu/sdu/advisor/
│   ├── config/                    # Spring Security & app configuration
│   ├── controller/                # MVC & REST endpoints
│   ├── exception/                 # Custom exception hierarchy
│   ├── model/                     # JPA entities & DTOs
│   ├── repository/                # Spring Data JPA repositories
│   ├── security/                  # Session authentication filter
│   └── service/                   # Business logic, GPA, PDF, AI services
├── src/main/resources/
│   ├── db/migration/              # Flyway SQL migrations
│   └── templates/                 # Thymeleaf views
└── src/test/java/                 # Unit, MVC, and security test suite
```

## Documentation

- [Documentation Index](docs/README.md)
- [Current Architecture Baseline](docs/architecture/current-architecture-baseline.md)
- [System Overview](docs/architecture/system-overview.md)
- [Database Schema](docs/db/schema.md)
- [Architecture Decision Records](docs/adr/)
- [Contributing](CONTRIBUTING.md)
