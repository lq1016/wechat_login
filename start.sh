#!/bin/bash

# 应用配置
APP_NAME="wechat-keycloak-auth"
JAR_FILE="wechat-keycloak-auth-0.0.1-SNAPSHOT.jar"
PID_FILE="/var/run/${APP_NAME}.pid"
LOG_FILE="/var/log/${APP_NAME}.log"

# JVM参数
JAVA_OPTS="-Xmx1024m -Xms512m -XX:+UseG1GC"

# Spring Boot配置
SPRING_OPTS="--server.port=8899"

start() {
    if [ -f $PID_FILE ]; then
        PID=$(cat $PID_FILE)
        if ps -p $PID > /dev/null; then
            echo "$APP_NAME is already running (PID: $PID)"
            return 1
        else
            rm -f $PID_FILE
        fi
    fi
    
    echo "Starting $APP_NAME (No Database Required)..."
    nohup java $JAVA_OPTS -jar $JAR_FILE $SPRING_OPTS > $LOG_FILE 2>&1 &
    echo $! > $PID_FILE
    echo "$APP_NAME started (PID: $(cat $PID_FILE))"
    echo "Application will be available at: http://localhost:8899"
}

stop() {
    if [ -f $PID_FILE ]; then
        PID=$(cat $PID_FILE)
        if ps -p $PID > /dev/null; then
            echo "Stopping $APP_NAME (PID: $PID)..."
            kill $PID
            
            # 等待进程结束
            for i in {1..30}; do
                if ! ps -p $PID > /dev/null; then
                    break
                fi
                sleep 1
            done
            
            # 如果进程仍在运行，强制杀死
            if ps -p $PID > /dev/null; then
                echo "Force killing $APP_NAME..."
                kill -9 $PID
            fi
            
            rm -f $PID_FILE
            echo "$APP_NAME stopped"
        else
            echo "$APP_NAME is not running"
            rm -f $PID_FILE
        fi
    else
        echo "$APP_NAME is not running"
    fi
}

status() {
    if [ -f $PID_FILE ]; then
        PID=$(cat $PID_FILE)
        if ps -p $PID > /dev/null; then
            echo "$APP_NAME is running (PID: $PID)"
            echo "Application URL: http://localhost:8899"
        else
            echo "$APP_NAME is not running (stale PID file)"
            rm -f $PID_FILE
        fi
    else
        echo "$APP_NAME is not running"
    fi
}

restart() {
    stop
    sleep 2
    start
}

case "$1" in
    start)
        start
        ;;
    stop)
        stop
        ;;
    status)
        status
        ;;
    restart)
        restart
        ;;
    *)
        echo "Usage: $0 {start|stop|status|restart}"
        echo "This application runs without database dependencies."
        exit 1
        ;;
esac

exit 0