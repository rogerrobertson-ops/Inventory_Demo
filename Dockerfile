FROM eclipse-temurin:17-jre
WORKDIR /app
COPY target/*.jar app.jar
EXPOSE 8080
<<<<<<< HEAD
ENTRYPOINT [&quot;java&quot;,&quot;-jar&quot;,&quot;app.jar&quot;]
=======
ENTRYPOINT ["java","-jar","app.jar"]
>>>>>>> 852c604511a9b31c5a7907f9d685347fb1bbc697
