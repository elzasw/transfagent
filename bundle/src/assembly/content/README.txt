TransfAgent - transformation agent for ARON
===========================================

Binary distribution of TransfAgent, the transformation agent of ARON
(ARchive ONline). The agent takes archival descriptions and digital objects
from the source systems (ELZA, PEvA II, files on disk), transforms them into
ARON's publication format and delivers them to the ARON core. It keeps the
public portal separated from the internal information systems.


Contents of this bundle
-----------------------

  transfagent.jar                   the whole application - the agent and its
                                    administration web UI in one executable
                                    jar with an embedded web server
  config/transfagent.yml.template   annotated configuration template
  csc-metrics.json                  metrics profile for the CSC monitoring
                                    (see Monitoring below)
  doc/                              administrator documentation (in Czech),
                                    HTML: open doc/index.html
  README.txt                        this file
  LICENSE.txt                       license terms

The bundle does not contain types.yaml, the configuration of the record types.
It must be identical to the one of the ARON portal the agent publishes to, so
it is taken from the portal installation (step 4 below).

The administrator documentation (in Czech) of this version is in doc/; the
documentation of the current release is published at
https://docs.lightcomp.cz/aron/transfagent/


Requirements
------------

  * Java 11
  * PostgreSQL
  * for JPEG 2000 images the native libraries OpenJPEG and libjpeg-turbo;
    on Debian: apt install libopenjp2-7 libturbojpeg0
  * an ARON portal (ARON 1 or ARON 2) whose internal interfaces the agent
    can reach


Installation
------------

1) Create a database and a database user, and make that user its owner:

     createuser -P transfagent
     createdb -E UTF-8 --locale=cs_CZ.UTF-8 -T template0 -O transfagent transfagent

   template0 is needed because the default template, template1, usually
   carries the server's own locale, and PostgreSQL refuses to create a
   database with another collation from it. The schema itself is created and
   upgraded by the agent on startup.

2) Unpack this bundle into an installation directory, for example
   /opt/transfagent. The result is transfagent.jar with a config/ directory
   next to it.

3) Copy the template and edit your copy:

     cp config/transfagent.yml.template config/transfagent.yml

   At a minimum set the database connection (spring.datasource), the working
   directory (aron.workDir), the connection to the ARON core (aronCore), the
   administrator password (ui.adminPassword) and at least one data source
   (elza, peva2 or filestore). Every section is described in the template.

4) Copy types.yaml from the installation of the ARON portal to
   config/types.yaml.

5) Start the agent from the installation directory:

     java -jar transfagent.jar

   It reads config/transfagent.yml relative to the working directory, so
   start it from the installation directory.

6) Check that it is running. The agent serves the WSDL of the service the
   ARON core calls, and the administration UI (user admin):

     http://localhost:8088/ws/ApuTransformManager?wsdl
     http://localhost:8088/

   and, on the agent's host only, its health:

     curl http://127.0.0.1:8089/actuator/health/readiness

   Then configure automatic startup as a service, for example a systemd unit
   /etc/systemd/system/transfagent.service:

     [Unit]
     Description=ARON Transfagent
     After=network.target postgresql.service

     [Service]
     User=transfagent
     WorkingDirectory=/opt/transfagent
     ExecStart=/usr/bin/java -jar transfagent.jar
     SuccessExitStatus=143

     [Install]
     WantedBy=multi-user.target

7) In the configuration of the ARON portal, set the address of the
   transformation agent to http://<agent host>:8088/ws/ApuTransformManager
   (ARON 2: transformation-agent-url).


Network
-------

The SOAP interface /ws/* on port 8088 is called by the ARON core and needs no
login. Keep the port on an internal network; never publish it to the internet
through a reverse proxy. The same applies to the internal interfaces of the
portal the agent calls (/cxf/* of the ARON core).

The monitoring endpoints listen on a port of their own, 8089, bound to
127.0.0.1: they need no login and are reachable from the agent's host only.


Monitoring
----------

The agent reports its health and metrics for the deployment scripts and for
CSC, as ARON 2 does:

  http://127.0.0.1:8089/actuator/health/readiness
      UP when the agent has started, its database answers and its working
      directory has free space (HTTP 200; 503 otherwise)
  http://127.0.0.1:8089/actuator/prometheus
      metrics in the Prometheus format; csc-metrics.json says which of them
      CSC reads, what they mean and when it alerts

The port is server.port + 1, or the next free one up to server.port + 10;
management.server.port sets it (-1 switches the endpoints off). The systems
the agent feeds and reads (ARON core, ELZA, PEvA II, external transformers)
are not part of the health: their outage shows as a stuck queue.

Each queue of the agent is worked by a thread of its own. Its "progress age"
is the time since it last finished an item or found nothing to do, so it
grows only while the queue is stuck. When CSC alerts:

  transfagent.core_queue.progress_age_seconds
      The first item of core_queue keeps failing (items are sent in order) or
      the ARON core does not answer. The log shows "Error in sending data";
      the item and its error:
        SELECT core_queue_id, apusource_id, error_message
          FROM core_queue ORDER BY core_queue_id LIMIT 1;
  transfagent.dao_send.progress_age_seconds
      Sending a DAO keeps failing ("Error in sending dao", "transfer to
      server failed") or a transfer hangs.
  transfagent.transform.progress_age_seconds
      Image transformations do not finish: the external transformers
      (externaltransformers) do not answer, or "Fail to transform" repeats.
  transfagent.input.oldest_age_seconds
      A package waits in input/: the import is stuck, paused because the DAO
      queue is full, or leaves a package it cannot process ("Error in import
      file").
  transfagent.import.failing_age_seconds
      Every delivered package ends in error/; the reason is in the .err file
      next to it and in the log.
  transfagent.command.oldest_age_seconds
      A file in input/commands is not processed: no command processor knows
      its name, or its processing keeps failing.
  transfagent.peva.progress_age_seconds, transfagent.peva.failing_age_seconds
      The PEvA II synchronization fails or hangs: PEvA II unavailable, or
      rejected credentials.
  transfagent.db.last_success_age_seconds
      The database does not answer or the connection pool is exhausted.
  disk.free_bytes, jvm.memory.usage_after_gc
      Free space in the working directory; Java heap still full after GC
      (raise -Xmx).

The log also says where a queue is stuck. A thread working on one item for
longer than 30 minutes (monitoring.stuck-threshold-seconds) is logged once as
a WARN "appears STUCK" with the item and the thread's stack. A queue thread
that has ended is logged once as an ERROR "has ended without a stop
request"; that queue is not worked until the agent is restarted.


Upgrading
---------

Back up the database, stop the service, replace transfagent.jar with the one
from the new bundle and start the service again. The database schema is
upgraded on startup. Unpacking the new bundle over the installation directory
replaces only transfagent.jar, the template, README.txt and LICENSE.txt:
config/transfagent.yml and config/types.yaml are not part of the bundle and
stay as they are. Compare the new config/transfagent.yml.template with your
configuration for new options.
