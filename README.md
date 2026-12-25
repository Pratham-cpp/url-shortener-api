# URL shortener API

Spring Boot backend for a URL shortener with click analytics and a text to SQL question box.
The frontend lives in `url-shortener-ui`.

## Run locally

Needs JDK 25 and Docker.

```bash
cp .env.example .env          # then edit the values
docker compose up -d --wait   # PostgreSQL and Redis
./mvnw spring-boot:run
curl localhost:8080/actuator/health
```

Run the tests with `./mvnw verify`. They start their own PostgreSQL and Redis containers.

## Design notes

- **Flyway owns the schema.** Hibernate runs with `ddl-auto: validate`, so a mismatch between code and database fails at startup instead of silently changing tables.
- **Tests use real PostgreSQL and Redis** through Testcontainers, because the behaviour being tested (sequences, unique constraints, Lua scripts) does not exist in in-memory substitutes.
- **Own login with BCrypt and JWT.** Tokens are signed with HS256 because the same service issues and checks them, so a public/private key pair would add nothing. The decoder pins the algorithm.
- **Login does not reveal which emails exist.** Unknown email and wrong password return the same body, and both do one BCrypt comparison so they take the same time. (Signup does reveal it with a 409; hiding that needs email verification, which is out of scope.)
