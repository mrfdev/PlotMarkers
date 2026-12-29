#!/bin/sh
# Shared installed-JDK selection. Source this file; diagnostics go to stderr.

plotmarkers_resolve_java() (
    pm_major=$1
    pm_role=$2
    pm_home=$3
    if [ -z "$pm_home" ] && [ -n "${4:-}" ]; then
        echo "The explicit $pm_role JDK home is empty. Unset the override for discovery or select an installed Oracle JDK $pm_major." >&2
        exit 1
    fi
    if [ -z "$pm_home" ]; then
        if [ ! -x /usr/libexec/java_home ]; then
            echo "Oracle JDK $pm_major is required for $pm_role. Set the corresponding PLOTMARKERS_${pm_role}_JAVA_HOME to an installed Oracle JDK." >&2
            exit 1
        fi
        pm_home=$(/usr/libexec/java_home -F -v "$pm_major" 2>/dev/null) || {
            echo "No installed Oracle JDK $pm_major for $pm_role. Install it or set PLOTMARKERS_${pm_role}_JAVA_HOME; JDK downloads are disabled." >&2
            exit 1
        }
    fi
    case "$pm_home" in
        /*) ;;
        *) echo "JDK home must be an absolute path: $pm_home" >&2; exit 1 ;;
    esac
    pm_home=$(CDPATH= cd -P "$pm_home" 2>/dev/null && pwd -P) || {
        echo "Required Oracle JDK $pm_major for $pm_role is missing: $3" >&2
        exit 1
    }
    if [ ! -x "$pm_home/bin/java" ] || [ ! -x "$pm_home/bin/javac" ]; then
        echo "Required Oracle JDK $pm_major for $pm_role must contain bin/java and bin/javac: $pm_home" >&2
        exit 1
    fi
    pm_settings=$("$pm_home/bin/java" -XshowSettings:properties -version 2>&1) || {
        echo "Cannot execute the selected Oracle JDK $pm_major: $pm_home" >&2
        exit 1
    }
    pm_actual=$(printf '%s\n' "$pm_settings" | sed -n 's/^[[:space:]]*java.specification.version = //p')
    pm_vendor=$(printf '%s\n' "$pm_settings" | sed -n 's/^[[:space:]]*java.vendor = //p')
    pm_version=$(printf '%s\n' "$pm_settings" | sed -n 's/^[[:space:]]*java.runtime.version = //p')
    if [ "$pm_actual" != "$pm_major" ] || [ "$pm_vendor" != 'Oracle Corporation' ]; then
        echo "Required Oracle JDK $pm_major for $pm_role; found Java $pm_actual ($pm_vendor) at $pm_home. Select a valid installed Oracle JDK explicitly." >&2
        exit 1
    fi
    pm_compiler=$("$pm_home/bin/javac" -version 2>&1) || exit 1
    case "$pm_compiler" in
        "javac $pm_major"|"javac $pm_major."*|"javac $pm_major-"*) ;;
        *) echo "JDK compiler version mismatch at $pm_home: $pm_compiler" >&2; exit 1 ;;
    esac
    printf '%s JDK: %s | %s | %s\n' "$pm_role" "$pm_home" "$pm_version" "$pm_vendor" >&2
    printf '%s\n' "$pm_home"
)

plotmarkers_reject_java_overrides() {
    # Reject split -D/-P forms and injected JVM options for both Gradle and the Paper launcher.
    for pm_option in "$@" "${JAVA_OPTS:-}" "${GRADLE_OPTS:-}" "${JAVA_TOOL_OPTIONS:-}" "${_JAVA_OPTIONS:-}" "${JDK_JAVA_OPTIONS:-}"; do
        case "$pm_option" in
            *org.gradle.java.*|*org.gradle.toolchains.*|*java.home=*|*java.vendor=*|*java.specification.version=*)
                echo "JDK/toolchain property overrides are not allowed. Use PLOTMARKERS_BUILD_JAVA_HOME and PLOTMARKERS_TEST_JAVA_HOME (installed Oracle 25/27)." >&2
                return 1 ;;
        esac
    done
}

plotmarkers_select_test_java() {
    plotmarkers_reject_java_overrides || return 1
    PLOTMARKERS_TEST_JAVA_HOME=$(plotmarkers_resolve_java 27 TEST \
        "${PLOTMARKERS_TEST_JAVA_HOME-${ONE_MB_TEST_JAVA_HOME-}}" \
        "${PLOTMARKERS_TEST_JAVA_HOME+set}${ONE_MB_TEST_JAVA_HOME+set}") || return 1
    JAVA_HOME=$PLOTMARKERS_TEST_JAVA_HOME
    PATH="$JAVA_HOME/bin:$PATH"
    export PLOTMARKERS_TEST_JAVA_HOME JAVA_HOME PATH
}

plotmarkers_build_environment() {
    pm_root=$1
    shift
    # JVM criteria override JAVA_HOME and can provision a daemon before settings.gradle.
    if [ -e "$pm_root/gradle/gradle-daemon-jvm.properties" ]; then
        echo "Remove stale gradle/gradle-daemon-jvm.properties; this project selects its installed Oracle daemon JDK dynamically." >&2
        return 1
    fi
    plotmarkers_reject_java_overrides "$@" || return 1
    PLOTMARKERS_BUILD_JAVA_HOME=$(plotmarkers_resolve_java 25 BUILD \
        "${PLOTMARKERS_BUILD_JAVA_HOME-${ONE_MB_BUILD_JAVA_HOME-}}" \
        "${PLOTMARKERS_BUILD_JAVA_HOME+set}${ONE_MB_BUILD_JAVA_HOME+set}") || return 1
    PLOTMARKERS_TEST_JAVA_HOME=$(plotmarkers_resolve_java 27 TEST \
        "${PLOTMARKERS_TEST_JAVA_HOME-${ONE_MB_TEST_JAVA_HOME-}}" \
        "${PLOTMARKERS_TEST_JAVA_HOME+set}${ONE_MB_TEST_JAVA_HOME+set}") || return 1
    JAVA_HOME=$PLOTMARKERS_BUILD_JAVA_HOME
    PATH="$JAVA_HOME/bin:$PATH"
    export PLOTMARKERS_BUILD_JAVA_HOME PLOTMARKERS_TEST_JAVA_HOME JAVA_HOME PATH
}
