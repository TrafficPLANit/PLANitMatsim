# PLANitMatsim

![Master Branch](https://github.com/TrafficPLANit/PLANit/actions/workflows/maven_master.yml/badge.svg?branch=master)
![Develop Branch](https://github.com/TrafficPLANit/PLANit/actions/workflows/maven_develop.yml/badge.svg?branch=develop)

Repository allowing one to write a PLANit network with or without transit services to disk as a MATSim network with or without transit services.

> This repository has been implemented by the University of Sydney for the ATRC project. The ATRC is a project lead by the Australian Urban Research Infrastructure Network (AURIN) and is supported by the Australian Research Data Commons (ARDC). AURIN and the ARDC are funded by the National Collaborative Research Infrastructure Strategy (NCRIS).  
ATRC Investment: https://doi.org/10.47486/PL104  
ATRC RAiD: https://hdl.handle.net/102.100.100/102.100.100/399880 

## Settings files

The MATSim writers' settings can be made from YAML settings files, headed `planitMatsimWriterSettings: 1`.
How the files, their keys and the annotations behind them work is explained in the
[PLANitUtils technical readme](https://github.com/TrafficPLANit/PLANitUtils/blob/develop/technical_readme.md).

A minimal file:

```yaml
planitMatsimWriterSettings: 1
country: Australia
outputDirectory: matsim
network:
  fileName: sydney_network
```

made into settings and used with

```java
// country: whose coordinate reference system the files are written in when no destinationCrs is given
var settings = MatsimNetworkWriterSettings.createFromYaml(
    List.of(SettingsSource.ofFile(Path.of("matsim_writer.yaml"))));
var writer = MatsimNetworkWriterFactory.create(settings);
```

A relative path in a file is read against the folder of that file. The list can hold several files, applied in
order, so a later file changes what an earlier one set.

Every key with its description and default, a starting point for a file of your own, is written by

```java
new MatsimNetworkWriterSettings().writeToYamlFile(Path.of("matsim_network_writer.yaml"),
    SettingsFileContentType.ALL_KEYS, true, true);
```

with any of these settings classes:

| Writes | Settings class |
|---|---|
| the network | `MatsimNetworkWriterSettings` |
| the zoning | `MatsimZoningWriterSettings` |
| the public transport services | `MatsimPtServicesWriterSettings` |
| discrete demands, as plans | `MatsimDiscreteDemandsWriterSettings` |
| the network, zoning and services | `MatsimIntermodalWriterSettings` |

Keys without a default, such as `inputSource`, are written commented out, to fill in.

## Development

### Maven parent

PLANit MATSim has the following PLANit specific dependencies (See pom.xml):

* planit-parentpom
* planit-core
* planit-io
* planit-utils

Dependencies (except parent-pom) will be automatically downloaded from the PLANit website, (www.repository.goplanit.org)[https://repository.goplanit.org], or alternatively can be checked-out locally for local development. The shared PLANit Maven configuration can be found in planit-parent-pom which is defined as the parent pom of each PLANit repository.


### Maven deploy

Distribution management is setup via the parent pom such that Maven deploys this project to the PLANit online repository (also specified in the parent pom). To enable deployment ensure that you setup your credentials correctly in your settings.xml as otherwise the deployment will fail.

## Git Branching model

We adopt GitFlow as per https://nvie.com/posts/a-successful-git-branching-model/
