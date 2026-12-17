/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.example.tracker;

import org.eclipse.emf.common.util.EList;

import org.eclipse.emf.ecore.EObject;

/**
 * <!-- begin-user-doc -->
 * A representation of the model object '<em><b>Portfolio</b></em>'.
 * <!-- end-user-doc -->
 *
 * <p>
 * The following features are supported:
 * </p>
 * <ul>
 *   <li>{@link com.example.tracker.Portfolio#getName <em>Name</em>}</li>
 *   <li>{@link com.example.tracker.Portfolio#getProjects <em>Projects</em>}</li>
 * </ul>
 *
 * @see com.example.tracker.TrackerPackage#getPortfolio()
 * @model
 * @generated
 */
public interface Portfolio extends EObject {
	/**
	 * Returns the value of the '<em><b>Name</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Name</em>' attribute.
	 * @see #setName(String)
	 * @see com.example.tracker.TrackerPackage#getPortfolio_Name()
	 * @model
	 * @generated
	 */
	String getName();

	/**
	 * Sets the value of the '{@link com.example.tracker.Portfolio#getName <em>Name</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param value the new value of the '<em>Name</em>' attribute.
	 * @see #getName()
	 * @generated
	 */
	void setName(String value);

	/**
	 * Returns the value of the '<em><b>Projects</b></em>' containment reference list.
	 * The list contents are of type {@link com.example.tracker.Project}.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Projects</em>' containment reference list.
	 * @see com.example.tracker.TrackerPackage#getPortfolio_Projects()
	 * @model containment="true" resolveProxies="true"
	 *        annotation="http://humanfactor.com/emf/partitioning fragments='true'"
	 * @generated
	 */
	EList<Project> getProjects();

} // Portfolio
