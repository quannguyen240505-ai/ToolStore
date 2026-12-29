# Foundation validation — 29/12/2026 (Asia/Ho_Chi_Minh)

## Executed, PASS
- JDK Amazon Corretto 25.0.5.1; Apache Maven 3.9.16.
- Actual Maven `clean verify` with project POM and dependencies against the
  official repositories (Maven Central and TU Dresden), all sources compiled,
  including the integration test source.
- Unit test: 2 run, 0 failures, 0 errors, 0 skipped.
- Executable Spring Boot JAR repackaged successfully. Inspected the archive:
  Salespoint 11.0.0, Spring Boot 4.1.1, Bootstrap 5.3.8 and MySQL Connector/J
  9.7.0 present; no H2/Mockito runtime artifact observed.
- JaCoCo 0.8.14 report generated.
- CI YAML parsed and native MySQL shell script passed bash syntax validation.

Last build tail (without machine-specific paths):

```text
Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
spring-boot:4.1.1:repackage
jacoco:0.8.14:report
BUILD SUCCESS
Total time: 15.328 s
Finished at: 2026-12-29T00:01:04+07:00
```

## Pending, not PASS
- Native MySQL 8.4.13 binary and data-directory initialization were successful.
  Server startup was blocked by the validation environment:
  "Can't start server: UNIX Socket : Operation not permitted".
- Consequently the five Spring Boot/MySQL integration cases, real HTTP and
  security-chain behavior, schema creation and end-to-end startup have NOT
  been verified. Run `mvnw.cmd -Pmysql-it clean verify` with the two dedicated
  MySQL schemas as described in README.
- GitHub Actions workflow is supplied but has not run on GitHub yet.
- JAR and build output are deliberately excluded from the ZIP. Rebuild locally.
- Maven/Java runtime trust configuration used for validation is environment
  specific and is NOT included; do not disable certificate validation.

Only the project foundation is delivered. M03 and business use cases are
not implemented, and no 148 business scenarios are claimed to have passed.
