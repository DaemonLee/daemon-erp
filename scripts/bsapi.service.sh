#!/bin/bash
/opt/daemon-erp/jre26/bin/java -cp "custom/*:dist/*" utilities.apiServer -debug -ssl -port 8099 -config bs.cfg
