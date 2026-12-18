# TransfAgent

TransfAgent (transformation agent) is a component of ARON (ARchive ONline),
a publishing platform for archival data. It transforms input formats into
ARON's internal publication format and keeps the publication safely separated
from internal information systems. It can take data from the archival systems
ELZA and PEvA II, and it provides a WSDL interface through which the ARON core
requests archival publication units (APUs).

## Modules

| Module | Content |
|---|---|
| `aron-common` | Shared configuration classes (item types, YAML loader) |
| `transfagent` | The agent itself, a Spring Boot application |
| `transfagent-ui` | Web UI; its TypeScript API client is generated from the OpenAPI spec |
| `transfagent-tsp` | TypeSpec source of the REST API (`transfagent/src/main/resources/openapi/transfagent-api.yaml`) |

## Requirements

- Java 11
- Maven
- OpenJPEG, to run the tests (see below)

## Build

```
mvn install
```

To include the web UI (`transfagent-ui`) in the jar, build with `-Drelease`.
This runs `npm` in `transfagent-ui/frontend`, so Node.js and npm must be
installed:

```
mvn install -Drelease
```

The build also assembles the release bundle
`bundle/target/transfagent-<version>.zip`: `transfagent.jar`, the annotated
configuration template `config/transfagent.yml.template`, an installation
`README.txt` (from `bundle/src/assembly/content`) and the HTML documentation in
`doc/`, if it has been built (see *Documentation*). A release publishes this zip
as `com.lightcomp:transfagent-bundle`, together with the parent pom
`com.lightcomp:transfagent-parent` that the zip's pom refers to; the module jars
are not published.

### OpenJPEG

`javax.imageio.ImageIO` is used to read and transform images, and
[imageio-jnr](https://github.com/dbmdz/imageio-jnr) to read JPEG 2000 (JP2)
files. It needs native libraries:

- Linux (Debian): `sudo apt install libturbojpeg0 libopenjp2-7`
- Windows: download OpenJPEG from
  https://github.com/uclouvain/openjpeg/releases/tag/v2.5.3
  and put its `bin` folder on `PATH`.

To run the tests from the Windows command line:

```
SET PATH=%PATH%;<openjpeg>\bin
mvn install
```

To run the tests in Eclipse, set the environment variable `PATH` in the run
configuration to `<openjpeg>\bin;${env_var:PATH}`.

## Versions and branches

| Branch | Version in the poms | Purpose |
|---|---|---|
| `main` | `2.0-SNAPSHOT` | development of the next major version, 2.x |
| `1.x` | `1.0-SNAPSHOT` | development of the stable version, 1.x |
| `release-1.x` | `1.<minor>.<n>-SNAPSHOT` | releases of 1.x |

The development branches keep a fixed placeholder version. Only a release
branch changes its version: changes are merged from `1.x` into `release-1.x`,
and each release, made with maven-release-plugin, is tagged
`transfagent-<version>` and moves the branch to the next snapshot version.
A new minor version starts on the release branch alone: `release-1.x` is set
to `1.<minor>.0-SNAPSHOT` before its first release (1.1.0 after 1.0.1).

## Documentation

The administrator documentation (in Czech) is published as part of the ARON
documentation at https://docs.lightcomp.cz/aron/transfagent/:

- [1.x](https://docs.lightcomp.cz/aron/transfagent/1.x/): the released version
  (branch `release-1.x`)
- [next](https://docs.lightcomp.cz/aron/transfagent/next/): the next major
  version in development (branch `main`)

Each release bundle carries the documentation of its own version in `doc/`.

The sources are in [`doc/`](doc/) (Sphinx, reStructuredText). Build them with
`make html` in `doc/`, which needs Sphinx with `sphinx_rtd_theme` and
`sphinxcontrib-plantuml`, or on Windows with `doc\build-docker.bat`, which
builds in the Docker image the CI uses. The output, `doc/build/html`, is what
the bundle includes.

## History

Until December 2026 TransfAgent was developed in the ARON repository, in its
`src/` folder, with its documentation in ARON's `doc/`. Their history up to
ARON commit `cee1c7c9` was carried over with git filter-repo, and ARON dropped
its copy in commit `6dad5a2c`. Issue numbers in commit messages
(`ArchivOn 6642`, `#9735`) refer to Lightcomp's internal issue tracker.

## License

Apache License 2.0, see [LICENSE.txt](LICENSE.txt).
